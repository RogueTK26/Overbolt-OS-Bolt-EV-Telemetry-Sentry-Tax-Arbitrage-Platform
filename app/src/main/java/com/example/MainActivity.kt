package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.sentry.SentrySensorAndGuardMonitor
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.*
import com.example.overbolt.ui.screens.*
import com.example.ui.theme.*

/**
 * =========================================================================================
 * OVERBOLT OS — MAIN ACTIVITY & ADAPTIVE AUTOMOTIVE SHELL
 * =========================================================================================
 *
 * Extends FragmentActivity (subclass of ComponentActivity) so Jetpack BiometricPrompt can
 * verify the Primary Personal Phone owner before stopping Police Traffic Stop Mode.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OverBoltDebugLogger.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            OverBoltTheme {
                OverBoltAppShell()
            }
        }
    }
}

private enum class OverBoltTab(
    val routeId: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    COCKPIT("cockpit", "Cockpit", Icons.Filled.Speed, Icons.Outlined.Speed),
    TRIPS("trips", "Trips", Icons.Filled.Route, Icons.Outlined.Route),
    CHARGING("charging", "Charge", Icons.Filled.EvStation, Icons.Outlined.EvStation),
    BATTERY("battery", "Battery", Icons.Filled.BatteryChargingFull, Icons.Outlined.BatteryChargingFull),
    STUDIO("studio", "Media", Icons.Filled.LiveTv, Icons.Outlined.LiveTv),
    VAULT("vault", "Vault", Icons.Filled.FolderZip, Icons.Outlined.FolderZip)
}

private enum class DedicatedVehicleScreen(
    val routeId: String,
    val label: String,
    val icon: ImageVector
) {
    SENTRY("sentry_mode", "Sentry", Icons.Filled.Security),
    PASSENGER_CARE("passenger_care", "Care", Icons.Filled.MusicNote),
    WATCH_SIMULATOR("watch_simulator", "Watch", Icons.Filled.Watch),
    TRAFFIC_STOP("traffic_stop", "Stop", Icons.Filled.RadioButtonChecked)
}

@Composable
fun OverBoltAppShell(
    viewModel: OverBoltViewModel = viewModel()
) {
    var activeTab by remember { mutableStateOf(OverBoltTab.COCKPIT) }
    var activeDedicatedScreen by remember { mutableStateOf<DedicatedVehicleScreen?>(null) }
    var studioSubTab by remember { mutableIntStateOf(0) }

    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val latestPriusSummary by viewModel.latestPriusSummary.collectAsStateWithLifecycle()
    val campModeVisible by viewModel.campModeVisible.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val coord = viewModel.securityCoordinator
    val sentryPlacardVisible by coord.sentryDashPlacardVisible.collectAsStateWithLifecycle()
    val careDashVisible by coord.careDashOverlayVisible.collectAsStateWithLifecycle()
    val careAudioState by coord.careAudioState.collectAsStateWithLifecycle()
    val trafficStopOverlayVisible by coord.trafficStopOverlayVisible.collectAsStateWithLifecycle()
    val cameraState by coord.cameraPipelineState.collectAsStateWithLifecycle()
    val tsElapsed by coord.trafficStopElapsedSeconds.collectAsStateWithLifecycle()
    val tsSocialResults by coord.trafficStopSocialResults.collectAsStateWithLifecycle()
    val tsSegments by coord.trafficStopSegmentsUploaded.collectAsStateWithLifecycle()
    val tsPreStop by coord.trafficStopPreStopUploaded.collectAsStateWithLifecycle()
    val tsIiwey by coord.trafficStopIiweyQueued.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    // Return from dedicated vehicle screen to active tab, or from secondary tab to Cockpit
    BackHandler(enabled = activeDedicatedScreen != null || activeTab != OverBoltTab.COCKPIT) {
        if (activeDedicatedScreen != null) {
            activeDedicatedScreen = null
        } else {
            activeTab = OverBoltTab.COCKPIT
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
            viewModel.clearStatusBanner()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CarbonObsidian)
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        if (useNavigationRail) {
            // Wide / 10.2" Bolt EV Dash Canonical NavigationRail (shows all 6 core tabs + 3 dedicated modes)
            Scaffold(
                containerColor = CarbonObsidian,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    NavigationRail(
                        containerColor = SlateCockpit,
                        contentColor = CockpitTextPrimary
                    ) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            OverBoltTab.entries.forEach { tab ->
                                val selected = activeDedicatedScreen == null && activeTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        OverBoltDebugLogger.logUiPress("NAV_TAB_${tab.name}", "Switched to ${tab.label}")
                                        activeDedicatedScreen = null
                                        activeTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = BoltElectricCyan,
                                        selectedTextColor = BoltElectricCyan,
                                        indicatorColor = BoltCyanContainer,
                                        unselectedIconColor = CockpitTextSecondary,
                                        unselectedTextColor = CockpitTextSecondary
                                    ),
                                    modifier = Modifier.testTag("nav_rail_${tab.routeId}")
                                )
                            }
                            HorizontalDivider(
                                color = HairlineSlateBorder,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                            DedicatedVehicleScreen.entries.forEach { screen ->
                                val selected = activeDedicatedScreen == screen
                                val isEmergency = screen == DedicatedVehicleScreen.TRAFFIC_STOP
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { activeDedicatedScreen = screen },
                                    icon = {
                                        Icon(
                                            imageVector = screen.icon,
                                            contentDescription = screen.label
                                        )
                                    },
                                    label = { Text(screen.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = if (isEmergency) FaultCrimson else BoltElectricCyan,
                                        selectedTextColor = if (isEmergency) FaultCrimson else BoltElectricCyan,
                                        indicatorColor = if (isEmergency) FaultCrimsonDark else BoltCyanContainer,
                                        unselectedIconColor = if (isEmergency) FaultCrimson.copy(alpha = 0.8f) else CockpitTextSecondary,
                                        unselectedTextColor = if (isEmergency) FaultCrimson.copy(alpha = 0.8f) else CockpitTextSecondary
                                    ),
                                    modifier = Modifier.testTag("nav_rail_${screen.routeId}")
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        OverBoltMainContentHost(
                            activeTab = activeTab,
                            activeDedicatedScreen = activeDedicatedScreen,
                            studioSubTab = studioSubTab,
                            onSelectStudioSubTab = { studioSubTab = it },
                            onOpenDashTheater = {
                                activeDedicatedScreen = null
                                studioSubTab = 0
                                activeTab = OverBoltTab.STUDIO
                            },
                            onOpenDedicated = { activeDedicatedScreen = it },
                            onCloseDedicated = { activeDedicatedScreen = null },
                            viewModel = viewModel
                        )
                    }
                }
            }
        } else {
            // Handheld OnePlus 13 Bottom NavigationBar Layout
            Scaffold(
                containerColor = CarbonObsidian,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (activeDedicatedScreen == null) {
                        NavigationBar(
                            containerColor = SlateCockpit,
                            tonalElevation = 4.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            OverBoltTab.entries.forEach { tab ->
                                val selected = activeTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        OverBoltDebugLogger.logUiPress("NAV_TAB_${tab.name}", "Switched to ${tab.label}")
                                        activeTab = tab
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = BoltElectricCyan,
                                        selectedTextColor = BoltElectricCyan,
                                        indicatorColor = BoltCyanContainer,
                                        unselectedIconColor = CockpitTextSecondary,
                                        unselectedTextColor = CockpitTextSecondary
                                    ),
                                    modifier = Modifier.testTag("nav_bar_${tab.routeId}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    OverBoltMainContentHost(
                        activeTab = activeTab,
                        activeDedicatedScreen = activeDedicatedScreen,
                        studioSubTab = studioSubTab,
                        onSelectStudioSubTab = { studioSubTab = it },
                        onOpenDashTheater = {
                            activeDedicatedScreen = null
                            studioSubTab = 0
                            activeTab = OverBoltTab.STUDIO
                        },
                        onOpenDedicated = { activeDedicatedScreen = it },
                        onCloseDedicated = { activeDedicatedScreen = null },
                        viewModel = viewModel
                    )
                }
            }
        }
    }

    // Feature #1: Prius-Style Instant End-of-Trip Summary Modal
    latestPriusSummary?.let { (tripId, summary) ->
        PriusTripSummaryDialog(
            tripId = tripId,
            summary = summary,
            onClassify = { id, cls -> viewModel.reclassifyTripById(id, cls) },
            onSpeakAgain = { script -> viewModel.audioCoach.speakWithAudioDucking(script) },
            onDismiss = { viewModel.dismissPriusSummary() }
        )
    }

    // Feature #15: Full-Screen High-Contrast Camp / Dog Mode Banner
    if (campModeVisible) {
        CampDogModeOverlay(
            customMessage = settings.campModeCustomMessage,
            cabinTempF = telemetry.cabinTempFahrenheit,
            socPercent = telemetry.displayedSocPercent.takeIf { it > 0.0 } ?: 68.0,
            remainingKwh = telemetry.remainingKwh.takeIf { it > 0.0 } ?: 44.0,
            onUpdateMessage = { msg -> viewModel.updateSettings { it.copy(campModeCustomMessage = msg) } },
            onClose = { viewModel.setCampModeVisible(false) }
        )
    }

    // Full-Screen 10.2" Sentry Active Dash Placard (Car-On Delivery / Shopping)
    if (sentryPlacardVisible) {
        SentryActivePlacardOverlay(
            settings = settings,
            aux12vVolts = telemetry.aux12vVolts,
            cabinTempF = telemetry.cabinTempFahrenheit,
            familyPassMin = SentrySensorAndGuardMonitor.familyPassRemainingMinutes(settings),
            onDisarmWithPin = { pin -> coord.disarmSentry(pin) },
            onMinimizePlacard = { coord.setSentryDashPlacardVisible(false) }
        )
    }

    // Full-Screen 10.2" Passenger Care & Guest Audio Overlay
    if (careDashVisible) {
        PassengerCareDashOverlay(
            settings = settings,
            audioState = careAudioState,
            cabinTempF = telemetry.cabinTempFahrenheit,
            socPercent = telemetry.displayedSocPercent.takeIf { it > 0.0 } ?: 68.0,
            remainingKwh = telemetry.remainingKwh.takeIf { it > 0.0 } ?: 44.0,
            onActivateGuestAudio = { coord.activateGuestAudioFlow() },
            onConfirmGuestConnected = { coord.careAudioController.confirmGuestConnected() },
            onOpenBluetoothSettings = { coord.careAudioController.openAndroidBluetoothSettings() },
            onSendMediaKey = { code -> coord.careAudioController.sendMediaKey(code) },
            onAdjustVolume = { up -> coord.careAudioController.adjustMusicVolume(up) },
            onDriverReturned = { coord.driverReturnedReclaimAudio() },
            onClose = { coord.closePassengerCareDash() }
        )
    }

    // Full-Screen LOCKED 10.2" Police Traffic Stop Legal Warning + Public QR (Highest Z-order!)
    if (trafficStopOverlayVisible) {
        TrafficStopLockedOverlay(
            settings = settings,
            elapsedSeconds = tsElapsed,
            audioLevelDb = cameraState.liveAudioLevelDb,
            segmentsUploaded = tsSegments,
            preStopUploaded = tsPreStop,
            iiweyQueued = tsIiwey,
            socialResults = tsSocialResults,
            onVerifiedPrimaryPhoneStop = { coord.stopTrafficStopMode(verifiedByPrimaryPhone = true) },
            onAuthError = { msg -> viewModel.postStatus(msg) }
        )
    }
}

@Composable
private fun OverBoltMainContentHost(
    activeTab: OverBoltTab,
    activeDedicatedScreen: DedicatedVehicleScreen?,
    studioSubTab: Int,
    onSelectStudioSubTab: (Int) -> Unit,
    onOpenDashTheater: () -> Unit,
    onOpenDedicated: (DedicatedVehicleScreen) -> Unit,
    onCloseDedicated: () -> Unit,
    viewModel: OverBoltViewModel
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize()) {
        when (activeDedicatedScreen) {
            DedicatedVehicleScreen.SENTRY -> SentryModeScreen(
                viewModel = viewModel,
                onBack = onCloseDedicated
            )
            DedicatedVehicleScreen.PASSENGER_CARE -> PassengerCareScreen(
                viewModel = viewModel,
                onBack = onCloseDedicated
            )
            DedicatedVehicleScreen.WATCH_SIMULATOR -> WatchCompanionSimulatorScreen(
                viewModel = viewModel,
                onBack = onCloseDedicated
            )
            DedicatedVehicleScreen.TRAFFIC_STOP -> TrafficStopScreen(
                viewModel = viewModel,
                onBack = onCloseDedicated
            )
            null -> when (activeTab) {
                OverBoltTab.COCKPIT -> CockpitScreen(
                    viewModel = viewModel,
                    onOpenDashTheater = onOpenDashTheater,
                    onOpenSentryMode = { onOpenDedicated(DedicatedVehicleScreen.SENTRY) },
                    onOpenPassengerCare = { onOpenDedicated(DedicatedVehicleScreen.PASSENGER_CARE) },
                    onOpenWatchSimulator = { onOpenDedicated(DedicatedVehicleScreen.WATCH_SIMULATOR) },
                    onOpenTrafficStop = { onOpenDedicated(DedicatedVehicleScreen.TRAFFIC_STOP) }
                )
                OverBoltTab.TRIPS -> TripsLedgerScreen(
                    viewModel = viewModel,
                    onOpenWatchSimulator = { onOpenDedicated(DedicatedVehicleScreen.WATCH_SIMULATOR) }
                )
                OverBoltTab.CHARGING -> ChargingAndFrostScreen(viewModel = viewModel)
                OverBoltTab.BATTERY -> BatteryHealthScreen(viewModel = viewModel)
                OverBoltTab.STUDIO -> StudioAndTheaterHub(
                    selectedSubTab = studioSubTab,
                    onSelectSubTab = onSelectStudioSubTab,
                    viewModel = viewModel
                )
                OverBoltTab.VAULT -> VaultAndImporterScreen(
                    viewModel = viewModel,
                    onOpenWatchSimulator = { onOpenDedicated(DedicatedVehicleScreen.WATCH_SIMULATOR) }
                )
            }
        }

        // Dawn Photophobia Glare Guard: subtle warm amber blue-light filter overlay (passes all touches through)
        if (settings.amberGlareGuardEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ThermalAmber.copy(alpha = 0.14f))
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioAndTheaterHub(
    selectedSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    viewModel: OverBoltViewModel
) {
    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            SegmentedButton(
                selected = selectedSubTab == 0,
                onClick = { onSelectSubTab(0) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {
                    Icon(Icons.Filled.LiveTv, contentDescription = "Dash Theater", modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.testTag("subtab_dash_theater")
            ) {
                Text("YouTube & Theater")
            }
            SegmentedButton(
                selected = selectedSubTab == 1,
                onClick = { onSelectSubTab(1) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {
                    Icon(Icons.Filled.Videocam, contentDescription = "Dash Cam Studio", modifier = Modifier.size(18.dp))
                },
                modifier = Modifier.testTag("subtab_dash_cam")
            ) {
                Text("IIWEY Cam & Sentry")
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (selectedSubTab == 0) {
                CarTheaterScreen(viewModel = viewModel)
            } else {
                DashCamStudioScreen(viewModel = viewModel)
            }
        }
    }
}
