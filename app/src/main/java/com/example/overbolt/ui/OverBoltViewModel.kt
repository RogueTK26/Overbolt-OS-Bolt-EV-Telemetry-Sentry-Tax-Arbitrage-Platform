package com.example.overbolt.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.overbolt.audio.BoltAudioAndVoiceCoach
import com.example.overbolt.dashcam.IiweyDashCamClient
import com.example.overbolt.data.local.*
import com.example.overbolt.data.prefs.OverBoltPreferences
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.data.repository.OverBoltRepository
import com.example.overbolt.domain.AutoTripAndGeofenceCoordinator
import com.example.overbolt.domain.AutoTripDaemonPhase
import com.example.overbolt.domain.AutoTripLiveState
import com.example.overbolt.domain.CustodyAndTimewarpBackfillEngine
import com.example.overbolt.domain.FifoEnergyAndTaxArbitrageEngine
import com.example.overbolt.domain.GeofenceTagRole
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.domain.PotholeHitEvent
import com.example.overbolt.domain.PotholeZAxisSensorMonitor
import com.example.overbolt.domain.SavedGeofenceTag
import com.example.overbolt.domain.TimingFirewallGateItem
import com.example.overbolt.export.MechanicLookupProvider
import com.example.overbolt.export.MechanicSpecialty
import com.example.overbolt.export.OverBoltExporterAndDiagnostics
import com.example.overbolt.export.OverBoltUniversalImportExportEngine
import com.example.overbolt.importers.MlKitReceiptAndChargeOcrEngine
import com.example.overbolt.importers.ReceiptOcrProvider
import com.example.overbolt.importers.StreamingTimelineAndAbrpImporter
import com.example.overbolt.network.GitHubReleaseUpdater
import com.example.overbolt.network.GitHubUpdateUiState
import com.example.overbolt.network.WeatherFrostAndExternalApisClient
import com.example.overbolt.obd.BoltLiveTelemetry
import com.example.overbolt.obd.BoltObdBleClient
import com.example.overbolt.obd.BoltTelemetryForegroundService
import com.example.overbolt.obd.ScannedBleDevice
import com.example.overbolt.profiles.DashCamProviderRegistry
import com.example.overbolt.profiles.HardwareProfilePreset
import com.example.overbolt.profiles.OverBoltHardwareProfile
import com.example.overbolt.watch.ArmedShiftState
import com.example.overbolt.watch.OverBoltWatchBridgeServer
import com.example.overbolt.watch.WatchConnectivityStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * =========================================================================================
 * OVERBOLT OS — MASTER ANDROID VIEWMODEL (MVVM STATE HUB)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * A ViewModel survives phone screen rotations and holds all live UI state in reactive
 * `StateFlow` streams. Every button tap on any of our 6 screens calls a clean function here,
 * which coordinates Room SQLite, DataStore, Vgate BLE, ML Kit OCR, Open-Meteo, IIWEY N5,
 * and our FIFO Financial Engine on background threads without freezing the screen.
 */
class OverBoltViewModel(application: Application) : AndroidViewModel(application) {

    private val database = OverBoltDatabase.getInstance(application)
    private val preferences = OverBoltPreferences(application)
    private val repository = OverBoltRepository(database.dao(), preferences)

    val financialEngine = FifoEnergyAndTaxArbitrageEngine()
    val obdClient = BoltObdBleClient(
        context = application,
        scope = viewModelScope,
        on12vAutoRescueNeeded = { volts ->
            triggerEsp32Action(
                endpoint = "/api/remote-start",
                label = "12V Auto-Rescue (${String.format(Locale.US, "%.2f", volts)}V)"
            )
        },
        onAdapterConnected = { mac, _, isClassic ->
            viewModelScope.launch {
                repository.updateSettings {
                    it.copy(vgateMacAddress = mac, vgatePreferClassicSpp = isClassic)
                }
            }
        }
    )
    val audioCoach = BoltAudioAndVoiceCoach(application)
    private val timelineImporter = StreamingTimelineAndAbrpImporter(application, financialEngine)
    // Pure-FOSS F-Droid forks can swap this single line to ManualFallbackReceiptOcrProvider()
    private val ocrEngine: ReceiptOcrProvider = MlKitReceiptAndChargeOcrEngine(application)
    private val externalApis = WeatherFrostAndExternalApisClient()
    private val dashCamClient = IiweyDashCamClient()
    private val dashCamRegistry = DashCamProviderRegistry(dashCamClient)
    private val githubUpdater = GitHubReleaseUpdater()
    val exporter = OverBoltExporterAndDiagnostics(application)
    private val universalImportExport = OverBoltUniversalImportExportEngine(application)

    private val _potholeEvents = MutableStateFlow<List<PotholeHitEvent>>(emptyList())
    val potholeEvents: StateFlow<List<PotholeHitEvent>> = _potholeEvents.asStateFlow()

    private val _isPotholeLoggerActive = MutableStateFlow(false)
    val isPotholeLoggerActive: StateFlow<Boolean> = _isPotholeLoggerActive.asStateFlow()

    private val _dryRunImportReport = MutableStateFlow<OverBoltUniversalImportExportEngine.DryRunImportReport?>(null)
    val dryRunImportReport: StateFlow<OverBoltUniversalImportExportEngine.DryRunImportReport?> = _dryRunImportReport.asStateFlow()

    private val potholeMonitor = PotholeZAxisSensorMonitor(
        context = application,
        speedMphProvider = { telemetry.value.speedMph },
        onPotholeDetected = { hit ->
            _potholeEvents.value = (listOf(hit) + _potholeEvents.value).take(50)
            postStatus("Pothole impact logged: ${String.format(Locale.US, "%.2fG", hit.peakVerticalG)} @ ${hit.speedMphAtImpact.toInt()} mph")
        }
    )

    // Current installed app metadata (auto-populated by Gradle & GitHub Actions builds)
    val currentAppVersionName: String = BuildConfig.VERSION_NAME
    val currentAppVersionCode: Int = BuildConfig.VERSION_CODE
    val currentAppBuildUtc: String = BuildConfig.BUILD_TIMESTAMP_UTC
    val defaultBuildGithubRepo: String = BuildConfig.GITHUB_REPO
    val installedSigningCertShort: String? = githubUpdater.getInstalledSigningCertShort(application)

    private val _githubUpdateState = MutableStateFlow<GitHubUpdateUiState>(GitHubUpdateUiState.Idle)
    val githubUpdateState: StateFlow<GitHubUpdateUiState> = _githubUpdateState.asStateFlow()

    // Live download progress (0..100%) and cached APK handle for direct in-app GitHub updates
    private val _apkDownloadProgress = MutableStateFlow<Int?>(null)
    val apkDownloadProgress: StateFlow<Int?> = _apkDownloadProgress.asStateFlow()

    private val _downloadedUpdateApkFile = MutableStateFlow<File?>(null)
    val downloadedUpdateApkFile: StateFlow<File?> = _downloadedUpdateApkFile.asStateFlow()

    private val _apkInstallError = MutableStateFlow<String?>(null)
    val apkInstallError: StateFlow<String?> = _apkInstallError.asStateFlow()

    // --- Reactive Streams from Room & DataStore (initialized BEFORE coordinators/servers!) ---
    val telemetry: StateFlow<BoltLiveTelemetry> = obdClient.telemetry
    val isDrivingLocked: StateFlow<Boolean> = telemetry
        .map { it.speedMph > 5.0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)
    val discoveredBleDevices: StateFlow<List<ScannedBleDevice>> = obdClient.discoveredDevices

    val jobs: StateFlow<List<JobEntity>> = repository.activeJobs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trips: StateFlow<List<TripEntity>> = repository.allTrips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chargerStations: StateFlow<List<ChargerStationEntity>> = repository.chargerStations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val touRates: StateFlow<List<UtilityTouRateEntity>> = repository.touRates
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val chargeSessions: StateFlow<List<ChargeSessionEntity>> = repository.chargeSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vehicleBaseline: StateFlow<VehicleBaseline23kEntity?> = repository.vehicleBaseline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Auto-advancing Untouched Dash Trip Distance!
     * GM does NOT expose the instrument cluster's Trip A/B counter over OBD2, ONLY the master ECU
     * odometer (PID 01A6 / 2200A6). Once you enter your dash Trip reading ONCE and lock it to your
     * live ECU odometer, OverBolt automatically advances it forever:
     *   liveTrip = savedUntouchedTrip + max(0, liveEcuOdometer - savedAnchorOdometer)
     */
    val liveUntouchedTripMiles: StateFlow<Double> = combine(vehicleBaseline, telemetry) { base, t ->
        if (base == null) {
            0.0
        } else if (t.odometerMiles > base.ecuTotalOdometerMiles && base.ecuTotalOdometerMiles > 100.0) {
            base.untouchedDashTripMiles + (t.odometerMiles - base.ecuTotalOdometerMiles)
        } else {
            base.untouchedDashTripMiles
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val batteryHealthLogs: StateFlow<List<BatteryHealth96CellEntity>> = repository.batteryHealthLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dashCamClips: StateFlow<List<DashCamClipEntity>> = repository.dashCamClips
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val odometerLogs: StateFlow<List<OdometerLogEntity>> = repository.odometerLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val taxRules: StateFlow<List<TaxRuleEntity>> = repository.taxRules
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sentryEvents: StateFlow<List<SentryEventEntity>> = repository.sentryEvents
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val trafficStopSessions: StateFlow<List<TrafficStopSessionEntity>> = repository.trafficStopSessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // --- FLSA Pre-Shift Timewarp Audit & Private Custody Evidence Vault (Room v3) ---
    val shiftAuditLogs: StateFlow<List<ShiftAuditLogEntity>> = repository.shiftAuditLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val empiricalTimewarpDistribution: StateFlow<EmpiricalTimewarpDistribution> = shiftAuditLogs
        .map { CustodyAndTimewarpBackfillEngine.computeEmpiricalDistributions(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EmpiricalTimewarpDistribution())

    val custodyDayRecords: StateFlow<List<CustodyDayRecordEntity>> = repository.custodyDayRecords
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val custodyYearSummaries: StateFlow<List<CustodyAndTimewarpBackfillEngine.CustodyYearSummary>> =
        custodyDayRecords
            .map { CustodyAndTimewarpBackfillEngine.computeCustodySummariesByYear(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<OverBoltSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), OverBoltSettings())

    // Resolved active hardware profile (defaults to 2021 Chevy Bolt EV Reference Rig)
    val activeHardwareProfile: StateFlow<OverBoltHardwareProfile> = settings
        .map { OverBoltHardwareProfile.fromSettings(it) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            OverBoltHardwareProfile.fromSettings(OverBoltSettings())
        )

    // --- Interactive UI States ---
    private val _selectedJobId = MutableStateFlow<Long?>(null)
    val selectedJobId: StateFlow<Long?> = _selectedJobId.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    // --- Security, Care, Traffic Stop & Watch Bridge Coordinators ---
    val securityCoordinator = com.example.overbolt.sentry.OverBoltSecurityCoordinator(
        context = application,
        scope = viewModelScope,
        repository = repository,
        externalApis = externalApis,
        dashCamClient = dashCamClient,
        settingsProvider = { settings.value },
        telemetryProvider = { telemetry.value },
        discoveredBleProvider = { discoveredBleDevices.value },
        onStatusBanner = { msg -> postStatus(msg) }
    )
    private val watchBridgeServer = OverBoltWatchBridgeServer(
        context = application,
        scope = viewModelScope,
        telemetryProvider = { telemetry.value },
        latestTripProvider = { trips.value.firstOrNull() },
        settingsProvider = { settings.value },
        onClassifyLatestTrip = { classification ->
            trips.value.firstOrNull()?.let { latest ->
                reclassifyTrip(latest, classification)
            }
        },
        onTriggerRemoteClimate = {
            triggerEsp32Action("/api/remote-start", "Watch Remote Climate Start")
        },
        onGrantFamilyPass = { mins ->
            securityCoordinator.grantFamilyPass(mins)
        },
        onActivateTrafficStop = {
            securityCoordinator.activateTrafficStopMode(isTestMode = false)
        },
        onShiftAuditReceived = { enrichedLog ->
            saveWatchShiftAudit(enrichedLog)
        }
    )

    val watchBridgeRunning: StateFlow<Boolean> = watchBridgeServer.isRunning
    val lastWatchSyncMs: StateFlow<Long> = watchBridgeServer.lastWatchSyncMs
    val armedShiftState: StateFlow<ArmedShiftState> = watchBridgeServer.armedShiftState
    val watchConnectivityStatus: StateFlow<WatchConnectivityStatus> = watchBridgeServer.receiptStatus
    val hasBundledWatchZpk: Boolean = watchBridgeServer.hasBundledWatchZpk()

    val autoTripCoordinator = AutoTripAndGeofenceCoordinator(
        context = application,
        scope = viewModelScope,
        settingsProvider = { settings.value },
        telemetryProvider = { telemetry.value },
        defaultJobClassificationProvider = {
            val activeJob = jobs.value.firstOrNull { it.id == _selectedJobId.value }
            val cls = activeJob?.defaultClassification ?: TripClassification.BUSINESS
            val purpose = activeJob?.defaultPurposeTemplate ?: "Auto-logged Bolt EV drive"
            cls to purpose
        },
        onRequestAutoVgateScan = {
            val conn = telemetry.value.connectionState
            if (conn == com.example.overbolt.obd.ObdConnectionState.DISCONNECTED) {
                startVgateScan()
            }
        },
        onWorkGeofenceArrived = { siteLabel ->
            watchBridgeServer.armWorkShiftOnGeofenceArrival(site = siteLabel)
            postStatus("Arrived at Work Geofence ($siteLabel) • Armed T0 Shift Audit for Watch.")
        },
        onWorkChargerPluggedIn = {
            watchBridgeServer.recordWorkChargePlugIn()
            postStatus("Workplace ChargePoint L2 detected inside Work Geofence • Anchored T1.")
        },
        onOvernightResidenceConfirmed = { dateIso, residenceLabel ->
            viewModelScope.launch {
                val existing = custodyDayRecords.value.any { it.dateIso == dateIso }
                if (!existing) {
                    val autoRecord = CustodyAndTimewarpBackfillEngine.createManualCustodyDay(
                        dateIso = dateIso,
                        overnightCustodian = "PARENT_A",
                        residenceTag = residenceLabel,
                        scheduleRegime = "AUTO_GEOFENCE",
                        hadSchoolTransport = false,
                        hadTherapySession = false,
                        hadMedicalDental = false,
                        hadEnrichmentActivity = false,
                        summaryNotes = "Auto-verified parked inside Overnight Geofence ($residenceLabel)"
                    )
                    if (autoRecord != null) {
                        repository.upsertCustodyDay(autoRecord)
                        postStatus("Overnight Geofence ($residenceLabel) verified • Stamped SHA-256 day $dateIso.")
                    }
                }
            }
        },
        onAutoTripCompleted = { payload ->
            finishActiveOrLogTrip(
                milesDriven = payload.milesDriven,
                netKwhConsumed = payload.netKwhConsumed,
                regenKwh = payload.regenKwhCaptured,
                startLabel = payload.startLabel,
                endLabel = payload.endLabel,
                classification = payload.classification,
                businessPurpose = payload.businessPurpose,
                startOdo = payload.startOdo,
                endOdo = payload.endOdo,
                startLat = payload.startLat,
                startLng = payload.startLng,
                endLat = payload.endLat,
                endLng = payload.endLng,
                routePoints = payload.routePoints,
                sourceTypeOverride = payload.sourceType,
                tripStartEpochOverride = payload.startEpochMs
            )
        },
        onResetObdTripAccumulators = {
            obdClient.resetActiveTripAccumulators()
        },
        onStatusMessage = { msg -> postStatus(msg) }
    )

    val autoTripState: StateFlow<AutoTripLiveState> = autoTripCoordinator.state
    val savedGeofenceTags: StateFlow<List<SavedGeofenceTag>> = settings
        .map { AutoTripAndGeofenceCoordinator.parseGeofenceTags(it.savedGeofenceTagsJson) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _latestPriusSummary = MutableStateFlow<Pair<Long, FifoEnergyAndTaxArbitrageEngine.PriusTripFinancialSummary>?>(null)
    val latestPriusSummary: StateFlow<Pair<Long, FifoEnergyAndTaxArbitrageEngine.PriusTripFinancialSummary>?> = _latestPriusSummary.asStateFlow()

    private val _campModeVisible = MutableStateFlow(false)
    val campModeVisible: StateFlow<Boolean> = _campModeVisible.asStateFlow()

    private val _frostForecast = MutableStateFlow<WeatherFrostAndExternalApisClient.FrostThawForecast?>(null)
    val frostForecast: StateFlow<WeatherFrostAndExternalApisClient.FrostThawForecast?> = _frostForecast.asStateFlow()

    private val _dashCamStatus = MutableStateFlow<IiweyDashCamClient.DashCamConnectionStatus?>(null)
    val dashCamStatus: StateFlow<IiweyDashCamClient.DashCamConnectionStatus?> = _dashCamStatus.asStateFlow()

    private val _ocrResults = MutableStateFlow<List<MlKitReceiptAndChargeOcrEngine.ParsedOcrResult>>(emptyList())
    val ocrResults: StateFlow<List<MlKitReceiptAndChargeOcrEngine.ParsedOcrResult>> = _ocrResults.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    // Prevent repeating automatic audio triggers every second
    private var lastLowBatteryAlertMs = 0L
    private var lastDcfcAlertStage = 0

    init {
        viewModelScope.launch {
            OverBoltDatabase.seedReferenceTablesIfEmpty(database)
        }
        // Automatically select the first job once seeded
        viewModelScope.launch {
            jobs.filter { it.isNotEmpty() }.first().let { seeded ->
                if (_selectedJobId.value == null) _selectedJobId.value = seeded.first().id
            }
        }
        // Keep the local loopback Amazfit Balance 2 Watch Bridge synced with user settings
        viewModelScope.launch {
            settings
                .map { it.watchBridgeEnabled to it.watchBridgePort }
                .distinctUntilChanged()
                .collect { (enabled, port) ->
                    if (enabled) watchBridgeServer.start(port) else watchBridgeServer.stop()
                }
        }
        // Mirror live Vgate 2S telemetry to Android Auto's CarAppService shared bus
        viewModelScope.launch {
            telemetry.collect { live ->
                com.example.overbolt.auto.OverBoltCarSharedBus.publishTelemetry(live)
            }
        }
        // Sync Low-Power Background Geofence & Bluetooth Auto-Trip Daemon with Settings
        viewModelScope.launch {
            settings.collect { cur ->
                autoTripCoordinator.syncWithSettings(cur)
            }
        }
        // Keep the persistent notification strictly accurate and alive at low power when background auto-trip is enabled
        viewModelScope.launch {
            combine(
                watchBridgeRunning,
                telemetry.map { it.connectionState }.distinctUntilChanged(),
                settings.map { it.autoBackgroundTripEnabled }.distinctUntilChanged(),
                autoTripState.map { it.phase }.distinctUntilChanged()
            ) { watchReady, connState, bgAutoTrip, tripPhase ->
                listOf(watchReady, connState, bgAutoTrip, tripPhase)
            }.distinctUntilChanged().collect { values ->
                val watchReady = values[0] as Boolean
                val connState = values[1] as com.example.overbolt.obd.ObdConnectionState
                val bgAutoTrip = values[2] as Boolean
                val tripPhase = values[3] as AutoTripDaemonPhase

                val carConnected = connState == com.example.overbolt.obd.ObdConnectionState.CONNECTED_LIVE_CAN
                val carLooking = connState == com.example.overbolt.obd.ObdConnectionState.SCANNING_VGATE ||
                    connState == com.example.overbolt.obd.ObdConnectionState.CONNECTING_GATT ||
                    connState == com.example.overbolt.obd.ObdConnectionState.INITIALIZING_ELM327
                val carActive = carConnected || carLooking

                val parts = mutableListOf<String>()
                when {
                    tripPhase == AutoTripDaemonPhase.ACTIVE_RECORDING -> parts.add("Auto-logging drive")
                    tripPhase == AutoTripDaemonPhase.GRACE_DEBOUNCE -> parts.add("Trip parked (grace timer)")
                    carConnected -> parts.add("Connected to your car")
                    carLooking -> parts.add("Looking for your car")
                    bgAutoTrip -> parts.add("Low-power geofence & BT standby")
                }
                if (watchReady) parts.add("Watch link ready")
                val subtitle = parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")

                if (subtitle != null) {
                    BoltTelemetryForegroundService.startOrUpdate(
                        context = getApplication(),
                        statusText = subtitle,
                        carActive = carActive || bgAutoTrip,
                        locationWatchActive = bgAutoTrip
                    )
                } else {
                    BoltTelemetryForegroundService.stop(getApplication())
                }
            }
        }
        // Observe live telemetry for automatic Low-Battery Voice Coach, DCFC Step-Down Cliff, Auto-Trip & Sentry Speed Guard
        viewModelScope.launch {
            telemetry.collect { t ->
                securityCoordinator.observeLiveObdTelemetry(t)
                autoTripCoordinator.onObdTelemetryUpdated(t)
                val curSettings = settings.value
                val now = System.currentTimeMillis()
                if (t.isTripActive && curSettings.lowBatteryVoiceCoachEnabled &&
                    t.rawHdSocPercent in 1.0..curSettings.lowBatteryThresholdPercent &&
                    now - lastLowBatteryAlertMs > 60_000L
                ) {
                    lastLowBatteryAlertMs = now
                    audioCoach.buildAndSpeakLowBatteryCoach(
                        rawSocPercent = t.rawHdSocPercent,
                        remainingKwh = t.remainingKwh,
                        currentSpeedMph = t.speedMph,
                        cabinHvacKw = t.cabinHeaterKw + t.acCompressorKw,
                        recentEfficiencyMiPerKwh = t.recent5MiEfficiency
                    )
                }
                if (t.isDcfcActive) {
                    val stage = when {
                        t.displayedSocPercent >= 68.0 -> 2
                        t.displayedSocPercent >= 55.0 -> 1
                        else -> 0
                    }
                    if (stage > lastDcfcAlertStage) {
                        lastDcfcAlertStage = stage
                        val uri = if (stage == 2) curSettings.dcfcStep2AudioUri else curSettings.dcfcStep1AudioUri
                        audioCoach.triggerDcfcStepDownAlert(stage, uri)
                        postStatus(
                            if (stage == 2) "DCFC 68% Unplug Cliff reached — triggered Step-2 audio alert!"
                            else "DCFC 55% Step-Down reached — triggered Step-1 audio alert!"
                        )
                    }
                } else {
                    lastDcfcAlertStage = 0
                }
            }
        }
    }

    fun postStatus(message: String) {
        com.example.overbolt.diagnostics.OverBoltDebugLogger.log("STATUS", "BANNER", message)
        _statusBanner.value = message
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun selectActiveJob(jobId: Long) {
        _selectedJobId.value = jobId
    }

    fun setCampModeVisible(visible: Boolean) {
        _campModeVisible.value = visible
    }

    fun dismissPriusSummary() {
        _latestPriusSummary.value = null
    }

    // =====================================================================================
    // OBD2 VGATE ICAR PRO 2S ACTIONS & SAFETY BENCH SIMULATION
    // =====================================================================================
    fun startVgateScan() {
        val s = settings.value
        obdClient.startScanForVgate(
            preferredMac = s.vgateMacAddress,
            preferClassicSpp = s.vgatePreferClassicSpp
        )
    }

    fun trigger96CellScan() {
        val queued = obdClient.request96CellScan()
        postStatus(
            if (queued) "Scanning all 96 HV battery cell groups from Bolt BECM (7E4) — takes ~5 seconds..."
            else "Connect Vgate iCar Pro 2S first to read all 96 live battery cells."
        )
    }

    fun connectVgateDevice(macAddress: String) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(vgateMacAddress = macAddress) }
        }
        obdClient.connectByMacAddress(macAddress)
    }

    fun disconnectVgate() {
        obdClient.disconnect()
    }

    fun startSafetyBenchSimulation(scenario: String) {
        obdClient.startSafetySimulation(scenario)
        postStatus("Park/Bench Safety Simulation started ($scenario) — not reading live CAN bus.")
    }

    fun stopSafetyBenchSimulation() {
        obdClient.stopSafetySimulation()
        postStatus("Safety Bench Simulation stopped.")
    }

    fun triggerManualLowBatteryCoach() {
        val t = telemetry.value
        val soc = if (t.rawHdSocPercent > 0.1) t.rawHdSocPercent else 10.2
        val remKwh = if (t.remainingKwh > 0.1) t.remainingKwh else 6.6
        val speed = if (t.speedMph > 1.0) t.speedMph else 65.0
        val hvac = if (t.cabinHeaterKw + t.acCompressorKw > 0.1) t.cabinHeaterKw + t.acCompressorKw else 3.4
        val script = audioCoach.buildAndSpeakLowBatteryCoach(soc, remKwh, speed, hvac, t.recent5MiEfficiency)
        postStatus(script)
    }

    fun testDcfcStepDownAudio(stage: Int) {
        val cur = settings.value
        val uri = if (stage >= 2) cur.dcfcStep2AudioUri else cur.dcfcStep1AudioUri
        audioCoach.triggerDcfcStepDownAlert(stage, uri)
        postStatus("Played DCFC Step-$stage alert audio.")
    }

    // =====================================================================================
    // VIRTUAL TPMS 4-WHEEL ROTATION MATRIX (Feature #14)
    // =====================================================================================
    fun swapTpmsFrontToBack() {
        viewModelScope.launch {
            repository.updateSettings { s ->
                s.copy(
                    tpmsSlotForFL = s.tpmsSlotForRL,
                    tpmsSlotForFR = s.tpmsSlotForRR,
                    tpmsSlotForRL = s.tpmsSlotForFL,
                    tpmsSlotForRR = s.tpmsSlotForFR
                )
            }
            postStatus("Virtual TPMS rotated Front ↔ Rear (no orange EL-50448 buzzer tool needed!).")
        }
    }

    fun swapTpmsCrossRotate() {
        viewModelScope.launch {
            repository.updateSettings { s ->
                s.copy(
                    tpmsSlotForFL = s.tpmsSlotForRR,
                    tpmsSlotForFR = s.tpmsSlotForRL,
                    tpmsSlotForRL = s.tpmsSlotForFR,
                    tpmsSlotForRR = s.tpmsSlotForFL
                )
            }
            postStatus("Virtual TPMS X-Cross rotated across all 4 wheels.")
        }
    }

    fun resetTpmsMatrix() {
        viewModelScope.launch {
            repository.updateSettings { s ->
                s.copy(tpmsSlotForFL = 0, tpmsSlotForFR = 1, tpmsSlotForRL = 2, tpmsSlotForRR = 3)
            }
            postStatus("Virtual TPMS reset to factory BCM sensor slots.")
        }
    }

    // =====================================================================================
    // LOGGING TRIPS & PRIUS END-OF-TRIP SUMMARY (Features #1, #3, #17)
    // =====================================================================================
    fun currentBatteryPoolState(): FifoEnergyAndTaxArbitrageEngine.BatteryCostPoolState {
        val s = settings.value
        val rate = if (s.poolCurrentKwh > 0.01) s.poolPaidDollars / s.poolCurrentKwh else 0.0
        return FifoEnergyAndTaxArbitrageEngine.BatteryCostPoolState(
            currentStoredKwh = s.poolCurrentKwh,
            totalPaidDollarsInPack = s.poolPaidDollars,
            totalFreeWorkSubsidyDollarsInPack = s.poolFreeSubsidyDollars,
            blendedPaidRatePerKwh = rate,
            freeElectronPercentage = s.poolFreePercent
        )
    }

    fun finishActiveOrLogTrip(
        milesDriven: Double,
        netKwhConsumed: Double,
        regenKwh: Double,
        startLabel: String,
        endLabel: String,
        classification: TripClassification,
        businessPurpose: String,
        startOdo: Double?,
        endOdo: Double?,
        startLat: Double? = null,
        startLng: Double? = null,
        endLat: Double? = null,
        endLng: Double? = null,
        routePoints: List<RoutePointEntity> = emptyList(),
        sourceTypeOverride: TripSourceType? = null,
        tripStartEpochOverride: Long? = null
    ) {
        viewModelScope.launch {
            val s = settings.value
            val t = telemetry.value
            val fallbackCoords = autoTripCoordinator.resolveCurrentCoordinates()
            val resolvedStartLat = startLat ?: fallbackCoords?.first ?: 0.0
            val resolvedStartLng = startLng ?: fallbackCoords?.second ?: 0.0
            val resolvedEndLat = endLat ?: fallbackCoords?.first ?: resolvedStartLat
            val resolvedEndLng = endLng ?: fallbackCoords?.second ?: resolvedStartLng

            val nowMs = System.currentTimeMillis()
            val safeMiles = milesDriven.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val safeNetKwh = netKwhConsumed.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val safeRegenKwh = regenKwh.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

            val tripStartMs = (tripStartEpochOverride
                ?: t.activeTripStartEpochMs.takeIf { it > 0L }
                ?: (nowMs - 1_200_000L)).coerceAtMost(nowMs - 1_000L)
            val safeEndMs = max(tripStartMs + 1_000L, nowMs)
            val cal = Calendar.getInstance().apply { timeInMillis = tripStartMs }
            val tripYear = cal.get(Calendar.YEAR)
            val irsRate = repository.getApplicableIrsRate(classification, tripStartMs, tripYear)
            val gasPrice = s.manualGasFallbackPrice
            val gasStation = s.manualGasStationName
            val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val citation = "Local Gas Log ($dateStamp)"

            val poolBefore = currentBatteryPoolState()
            val (summary, updatedPool) = financialEngine.evaluateTripAndDrainPool(
                poolBeforeTrip = poolBefore,
                milesDriven = safeMiles,
                netKwhConsumed = safeNetKwh,
                classification = classification,
                activeIrsRatePerMile = irsRate,
                localGasPricePerGallon = gasPrice,
                gasStationCitation = "$gasStation @ $${String.format(Locale.US, "%.2f", gasPrice)}/gal",
                homeBaselineRatePerKwh = s.homeBaselineRatePerKwh
            )

            val activeJob = jobs.value.firstOrNull { it.id == _selectedJobId.value }
            val resolvedPurpose = businessPurpose.ifBlank {
                activeJob?.defaultPurposeTemplate ?: "Logged Bolt EV drive"
            }
            val resolvedStartOdo = startOdo ?: t.activeTripStartOdometer.takeIf { it > 0.0 }
            val resolvedEndOdo = endOdo ?: t.odometerMiles.takeIf { it > 0.0 }

            val trip = TripEntity(
                jobId = activeJob?.id,
                taxYear = tripYear,
                startTimeEpochMs = tripStartMs,
                endTimeEpochMs = safeEndMs,
                startLat = resolvedStartLat,
                startLng = resolvedStartLng,
                endLat = resolvedEndLat,
                endLng = resolvedEndLng,
                startLabel = startLabel.ifBlank { "Departure" },
                endLabel = endLabel.ifBlank { "Destination" },
                startOdometerMiles = resolvedStartOdo,
                endOdometerMiles = resolvedEndOdo,
                rawDistanceMiles = safeMiles,
                verifiedDistanceMiles = safeMiles,
                classification = classification,
                businessPurposeNote = resolvedPurpose,
                gracePeriodMinutes = s.gracePeriodMinutes,
                ocrMatchBufferMinutes = s.ocrMatchBufferMinutes,
                homeOfficeQualified = s.homeOfficeQualified,
                sourceType = sourceTypeOverride
                    ?: if (t.connectionState.name.contains("CONNECTED")) TripSourceType.LIVE_BOLT_OBD else TripSourceType.MANUAL,
                verificationStatus = if (resolvedStartOdo != null && resolvedEndOdo != null) {
                    VerificationStatus.OBD_ODOMETER_LOCKED
                } else {
                    VerificationStatus.MANUALLY_VERIFIED
                },
                startSocPercent = t.activeTripStartSoc,
                endSocPercent = t.displayedSocPercent,
                netKwhConsumed = safeNetKwh,
                regenKwhCaptured = safeRegenKwh,
                regenCaptureScorePercent = t.regenCaptureScorePercent,
                efficiencyMiPerKwh = summary.efficiencyMiPerKwh,
                equivalentMpge = summary.equivalentMpge,
                tractionMotorKwh = max(0.0, safeNetKwh * 0.82),
                cabinHvacKwh = max(0.0, safeNetKwh * 0.15),
                batteryHeaterKwh = max(0.0, safeNetKwh * 0.03),
                ambientTempFahrenheit = t.ambientTempFahrenheit,
                blendedElectricityRatePerKwh = poolBefore.blendedPaidRatePerKwh,
                paidElectricityCostUsd = summary.actualPaidElectricityCostUsd,
                freeWorkElectricityValueUsd = summary.freeWorkElectricitySavedUsd,
                gasReferencePricePerGal = gasPrice,
                gasStationNameAndAddress = gasStation,
                gasPriceSourceCitation = citation,
                prius50MpgEquivalentCostUsd = summary.prius50MpgGasCostUsd,
                ice28MpgEquivalentCostUsd = summary.standard28MpgGasCostUsd,
                irsDeductionValueUsd = summary.irsTaxDeductionUsd,
                netEvTaxArbitrageProfitUsd = summary.netEvArbitrageProfitUsd
            )

            val savedId = repository.saveTrip(trip, routePoints)
            obdClient.resetActiveTripAccumulators()
            persistPool(updatedPool)
            _latestPriusSummary.value = savedId to summary
            if (s.priusVoiceReadoutEnabled) {
                audioCoach.speakWithAudioDucking(summary.voiceAnnouncementScript)
            }
        }
    }

    fun reclassifyTrip(trip: TripEntity, newClassification: TripClassification) {
        viewModelScope.launch {
            val irsRate = repository.getApplicableIrsRate(newClassification, trip.startTimeEpochMs, trip.taxYear)
            val miles = trip.verifiedDistanceMiles ?: trip.rawDistanceMiles
            val irsVal = miles * irsRate
            val netArb = irsVal - trip.paidElectricityCostUsd
            repository.updateTrip(
                trip.copy(
                    classification = newClassification,
                    irsDeductionValueUsd = irsVal,
                    netEvTaxArbitrageProfitUsd = netArb
                )
            )
            postStatus("Updated trip classification to ${newClassification.name}.")
        }
    }

    fun verifyTripRouteDistance(trip: TripEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val pts = repository.getRoutePoints(trip.id)
                .map { it.latitude to it.longitude }
                .ifEmpty { listOf(trip.startLat to trip.startLng, trip.endLat to trip.endLng) }
            val result = externalApis.verifyTripRouteDistanceMiles(
                points = pts,
                googleRoadsApiKey = settings.value.googleRoadsApiKey
            )
            result.onSuccess { verified ->
                val irsRate = repository.getApplicableIrsRate(trip.classification, trip.startTimeEpochMs, trip.taxYear)
                val newIrs = verified.verifiedMiles * irsRate
                val newArb = newIrs - trip.paidElectricityCostUsd
                val newStatus = if (verified.providerUsed == "GPS_HAVERSINE") {
                    VerificationStatus.MANUALLY_VERIFIED
                } else {
                    VerificationStatus.ROADS_API_SNAPPED
                }
                repository.updateTrip(
                    trip.copy(
                        verifiedDistanceMiles = verified.verifiedMiles,
                        verificationStatus = newStatus,
                        irsDeductionValueUsd = newIrs,
                        netEvTaxArbitrageProfitUsd = newArb
                    )
                )
                postStatus("Verified route distance: ${String.format(Locale.US, "%.2f", verified.verifiedMiles)} mi via ${verified.providerUsed} (ephemeral path discarded).")
            }.onFailure { err ->
                postStatus("Route verify skipped: ${err.message}")
            }
            _isBusy.value = false
        }
    }

    fun reclassifyTripById(tripId: Long, newClassification: TripClassification) {
        val target = trips.value.firstOrNull { it.id == tripId } ?: return
        reclassifyTrip(target, newClassification)
        dismissPriusSummary()
    }

    fun deleteTrip(trip: TripEntity) {
        viewModelScope.launch { repository.deleteTrip(trip) }
    }

    // =====================================================================================
    // CHARGING SESSIONS, STATION DIRECTORY & HISTORICAL TOU RATES
    // =====================================================================================
    fun logChargingSession(
        stationName: String,
        chargerType: ChargerType,
        kwhBilledAtWall: Double,
        isFreeWork: Boolean,
        manualPaidCostUsd: Double?,
        useTouAutoCalc: Boolean,
        startEpochMs: Long = System.currentTimeMillis() - 7_200_000L,
        endEpochMs: Long = System.currentTimeMillis()
    ) {
        viewModelScope.launch {
            val s = settings.value
            val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(startEpochMs))
            val paidCost = when {
                isFreeWork -> 0.0
                manualPaidCostUsd != null -> manualPaidCostUsd
                useTouAutoCalc -> {
                    val rules = repository.getTouRatesForDate(isoDate)
                    financialEngine.calculateHistoricalTouSessionCost(
                        startEpochMs = startEpochMs,
                        endEpochMs = endEpochMs,
                        totalWallKwhBilled = kwhBilledAtWall,
                        activeTouRulesForDate = rules,
                        fallbackRatePerKwh = s.homeBaselineRatePerKwh
                    )
                }
                else -> kwhBilledAtWall * s.homeBaselineRatePerKwh
            }

            // Account for ~9% AC-to-DC onboard charger efficiency loss on Level 2 vs ~4% on DCFC
            val kwhAddedToPack = if (chargerType == ChargerType.PUBLIC_DCFC) {
                kwhBilledAtWall * 0.96
            } else {
                kwhBilledAtWall * 0.91
            }

            val updatedPool = financialEngine.mixChargeSessionIntoBatteryPool(
                previousPool = currentBatteryPoolState(),
                kwhAddedToPack = kwhAddedToPack,
                isFreeWorkChargePoint = isFreeWork,
                paidSessionCostUsd = paidCost,
                homeBaselineRatePerKwh = s.homeBaselineRatePerKwh
            )

            repository.saveChargeSession(
                ChargeSessionEntity(
                    stationId = null,
                    stationName = stationName.ifBlank { if (isFreeWork) "Public Charger" else "Home NeoCharge" },
                    chargerType = chargerType,
                    startTimeEpochMs = startEpochMs,
                    endTimeEpochMs = endEpochMs,
                    startSocPercent = 35.0,
                    endSocPercent = (35.0 + (kwhAddedToPack / 65.0) * 100.0).coerceAtMost(100.0),
                    kwhAddedToPack = kwhAddedToPack,
                    kwhBilledAtWall = kwhBilledAtWall,
                    isFreeWorkSession = isFreeWork,
                    paidCostUsd = paidCost,
                    shadowMarketValueUsd = if (isFreeWork) kwhBilledAtWall * s.homeBaselineRatePerKwh else 0.0,
                    effectiveCostPerKwhUsd = if (isFreeWork) 0.0 else paidCost / max(0.1, kwhAddedToPack),
                    resultingPoolTotalKwh = updatedPool.currentStoredKwh,
                    resultingPoolBlendedRatePerKwh = updatedPool.blendedPaidRatePerKwh,
                    importSource = "MANUAL"
                )
            )
            persistPool(updatedPool)
            postStatus(
                "Logged ${String.format(Locale.US, "%.1f", kwhAddedToPack)} kWh at $stationName. " +
                    "Pack blended rate is now $${String.format(Locale.US, "%.3f", updatedPool.blendedPaidRatePerKwh)}/kWh."
            )
        }
    }

    fun addChargerStation(
        name: String,
        network: String,
        type: ChargerType,
        isFree: Boolean,
        costPerKwh: Double,
        maxKw: Double,
        notes: String
    ) {
        viewModelScope.launch {
            repository.saveChargerStation(
                ChargerStationEntity(
                    stationName = name,
                    networkName = network,
                    chargerType = type,
                    latitude = 0.0,
                    longitude = 0.0,
                    isFreeCharging = isFree,
                    defaultCostPerKwhUsd = if (isFree) 0.0 else costPerKwh,
                    observedMaxKw = maxKw,
                    stallNotesAndTips = notes
                )
            )
            postStatus("Saved EV Charger station '$name' to your directory.")
        }
    }

    fun deleteChargerStation(station: ChargerStationEntity) {
        viewModelScope.launch { repository.deleteChargerStation(station) }
    }

    fun addTouRate(
        provider: String,
        planName: String,
        effectiveStart: String,
        effectiveEnd: String,
        period: TouPeriodType,
        isWeekend: Boolean,
        startHour: Int,
        endHour: Int,
        rateUsd: Double
    ) {
        viewModelScope.launch {
            repository.saveTouRate(
                UtilityTouRateEntity(
                    utilityProviderName = provider,
                    ratePlanName = planName,
                    effectiveStartDate = effectiveStart,
                    effectiveEndDate = effectiveEnd,
                    periodType = period,
                    isWeekendRate = isWeekend,
                    startHour24 = startHour,
                    endHour24 = endHour,
                    ratePerKwhUsd = rateUsd
                )
            )
            postStatus("Archived TOU utility rate ($planName • $period @ $${String.format(Locale.US, "%.3f", rateUsd)}/kWh).")
        }
    }

    fun deleteTouRate(rate: UtilityTouRateEntity) {
        viewModelScope.launch { repository.deleteTouRate(rate) }
    }

    // =====================================================================================
    // BATTERY HEALTH, 23,000-MILE BASELINE VAULT & DTC CLEARER
    // =====================================================================================
    fun save23kVehicleBaseline(
        untouchedTripMiles: Double,
        untouchedEfficiency: Double,
        ecuOdometer: Double,
        lifetimeAcKwh: Double,
        lifetimeDcfcKwh: Double,
        lifetimeDischargedKwh: Double,
        lifetimeRegenKwh: Double
    ) {
        viewModelScope.launch {
            val t = telemetry.value
            val baseline = VehicleBaseline23kEntity(
                capturedDateEpochMs = System.currentTimeMillis(),
                untouchedDashTripMiles = untouchedTripMiles,
                untouchedDashEfficiencyMiPerKwh = untouchedEfficiency,
                ecuTotalOdometerMiles = ecuOdometer,
                becmLifetimeKwhChargedAc = lifetimeAcKwh,
                becmLifetimeKwhChargedDcfc = lifetimeDcfcKwh,
                becmLifetimeKwhDischarged = lifetimeDischargedKwh,
                becmLifetimeKwhRegen = lifetimeRegenKwh,
                initialMeasuredCapacityAh = t.measuredCapacityAh,
                initialMeasuredPackKwh = t.totalUsablePackKwh
            )
            repository.saveVehicleBaseline(baseline)
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            repository.saveOdometerLog(
                OdometerLogEntity(
                    taxYear = Calendar.getInstance().get(Calendar.YEAR),
                    readingDate = dateStr,
                    odometerMiles = ecuOdometer,
                    logType = OdometerLogType.BASELINE_23K_SNAPSHOT,
                    notes = "Immortalized ${String.format(Locale.US, "%.1f", untouchedTripMiles)} mi untouched dash trip @ $untouchedEfficiency mi/kWh"
                )
            )
            postStatus("Immortalized your ${String.format(Locale.US, "%.0f", untouchedTripMiles)}-mile vehicle baseline in local Room vault!")
        }
    }

    fun snapshotCurrent96CellHealth() {
        viewModelScope.launch {
            val t = telemetry.value
            if (t.cell96Voltages.isEmpty() && t.aux12vVolts <= 0.1) {
                postStatus("Connect Vgate iCar Pro 2S (or run Bench Simulation) first to read live 96-cell BECM voltages.")
                return@launch
            }
            val minV = t.cell96Voltages.minOrNull() ?: 0.0
            val maxV = t.cell96Voltages.maxOrNull() ?: 0.0
            val sohPct = ((t.totalUsablePackKwh / 65.0) * 100.0).coerceIn(0.0, 105.0)
            repository.saveBatteryHealthLog(
                BatteryHealth96CellEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    odometerMiles = t.odometerMiles,
                    measuredCapacityAh = t.measuredCapacityAh,
                    estimatedUsableKwh = t.totalUsablePackKwh,
                    stateOfHealthPercent = sohPct,
                    packTempFahrenheit = t.packTempFahrenheit,
                    aux12vRestingVolts = t.aux12vVolts,
                    minCellVolts = minV,
                    maxCellVolts = maxV,
                    cellDeltaMillivolts = t.cellDeltaMillivolts,
                    weakestCellGroupNumber = t.weakestCellIndex,
                    all96CellVoltagesCsv = t.cell96Voltages.joinToString(",") { String.format(Locale.US, "%.3f", it) },
                    activeDtcFaultCodesCsv = t.activeDtcCodes.joinToString(",")
                )
            )
            postStatus("Saved 96-cell & 12V battery snapshot (Delta: ${String.format(Locale.US, "%.1f", t.cellDeltaMillivolts)} mV, SOH: ${String.format(Locale.US, "%.1f", sohPct)}%).")
        }
    }

    fun clearObdDtcFaults() {
        viewModelScope.launch {
            val ok = obdClient.clearStoredDtcFaults()
            postStatus(if (ok) "Sent Mode 04 Clear DTC command — cleared stored EV fault codes." else "Could not clear DTCs — verify Vgate BLE connection.")
        }
    }

    fun dispatchDiagnosticEmail() {
        val t = telemetry.value
        val s = settings.value
        val latest = batteryHealthLogs.value.firstOrNull()
        exporter.launchBatteryDiagnosticEmailIntent(
            recipientEmail = s.diagnosticAlertEmail,
            odometerMiles = if (t.odometerMiles > 0) t.odometerMiles else (latest?.odometerMiles ?: 0.0),
            cellDeltaMv = if (t.cellDeltaMillivolts > 0) t.cellDeltaMillivolts else (latest?.cellDeltaMillivolts ?: 0.0),
            weakestCellIndex = if (t.weakestCellIndex > 0) t.weakestCellIndex else (latest?.weakestCellGroupNumber ?: 1),
            aux12vVolts = if (t.aux12vVolts > 0) t.aux12vVolts else (latest?.aux12vRestingVolts ?: 12.6),
            activeDtcs = t.activeDtcCodes,
            latestLog = latest
        )
    }

    fun openIndependentMechanicLocator(
        overrideSpecialty: MechanicSpecialty? = null,
        overrideProvider: MechanicLookupProvider? = null
    ) {
        val s = settings.value
        val specialty = overrideSpecialty ?: MechanicSpecialty.fromId(s.mechanicDefaultSpecialty)
        val provider = overrideProvider ?: MechanicLookupProvider.fromId(s.mechanicLookupProvider)
        val msg = exporter.launchIndependentEvMechanicSearch(specialty, provider)
        postStatus(msg)
    }

    // =====================================================================================
    // WEATHER FROST PREDICTOR, ABRP WEBHOOK, IIWEY N5 & ESP32-S3 COMMANDS
    // =====================================================================================
    fun refreshFrostForecast(lat: Double? = null, lon: Double? = null) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val resolvedCoords: Pair<Double, Double>? = if (lat != null && lon != null) {
                lat to lon
            } else {
                val hasFine = androidx.core.content.ContextCompat.checkSelfPermission(
                    ctx,
                    android.Manifest.permission.ACCESS_FINE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val hasCoarse = androidx.core.content.ContextCompat.checkSelfPermission(
                    ctx,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasFine || hasCoarse) {
                    val lm = ctx.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
                    @Suppress("MissingPermission")
                    val loc = runCatching {
                        lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                            ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                            ?: lm?.getLastKnownLocation(android.location.LocationManager.PASSIVE_PROVIDER)
                    }.getOrNull()
                    loc?.let { it.latitude to it.longitude }
                } else {
                    null
                }
            }

            if (resolvedCoords == null) {
                postStatus("Enable Location permission (or obtain a GPS fix) so Open-Meteo can fetch your local frost curve.")
                return@launch
            }

            _isBusy.value = true
            val s = settings.value
            val t = telemetry.value
            val res = externalApis.fetchFrostAndThawForecast(
                latitude = resolvedCoords.first,
                longitude = resolvedCoords.second,
                plannedDepartureHour = s.plannedDepartureHour,
                plannedDepartureMinute = s.plannedDepartureMinute,
                currentSocPercent = if (t.displayedSocPercent > 0) t.displayedSocPercent else 65.0,
                isPluggedIn = t.isChargerPluggedIn
            )
            _isBusy.value = false
            res.onSuccess {
                _frostForecast.value = it
                postStatus("Updated Open-Meteo windshield frost curve (${it.frostThreatLevel}).")
            }.onFailure { err ->
                postStatus("Weather lookup failed: ${err.message}")
            }
        }
    }

    fun pushLiveAbrpTelemetry() {
        viewModelScope.launch {
            val s = settings.value
            val t = telemetry.value
            val coords = autoTripCoordinator.resolveCurrentCoordinates()
            val res = externalApis.pushTelemetryToAbrp(
                abrpUserToken = s.abrpUserToken,
                socPercent = t.displayedSocPercent,
                powerKw = t.instantPowerKw,
                speedMph = t.speedMph,
                lat = coords?.first ?: 0.0,
                lon = coords?.second ?: 0.0,
                packTempF = t.packTempFahrenheit,
                isCharging = t.isChargerPluggedIn
            )
            postStatus(res.getOrElse { it.message ?: "ABRP push failed." })
        }
    }

    fun triggerEsp32Action(endpoint: String, label: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val cur = settings.value
            val res = externalApis.sendEsp32BridgeCommand(
                esp32BaseUrl = cur.esp32BridgeBaseUrl,
                endpointPath = endpoint,
                esp32AuthToken = cur.esp32AuthToken
            )
            _isBusy.value = false
            postStatus("$label -> ${res.message}")
        }
    }

    fun applyHardwareProfilePreset(preset: HardwareProfilePreset) {
        viewModelScope.launch {
            repository.updateSettings { current ->
                OverBoltHardwareProfile.applyPresetToSettings(current, preset)
            }
            postStatus("Switched Hardware Profile -> ${preset.title}")
        }
    }

    fun probeIiweyDashCam() {
        viewModelScope.launch {
            _isBusy.value = true
            val profile = activeHardwareProfile.value
            val provider = dashCamRegistry.resolve(profile.dashCamDriver)
            val status = provider.probeAndListClips(profile)
            _dashCamStatus.value = status
            _isBusy.value = false
            postStatus(status.message)
        }
    }

    fun captureIiweySnapshotAndLogClip() {
        viewModelScope.launch {
            val t = telemetry.value
            val profile = activeHardwareProfile.value
            val provider = dashCamRegistry.resolve(profile.dashCamDriver)
            val snapRes = provider.requestLiveSnapshot(profile)
            val base = profile.dashCamBaseUrl.trimEnd('/')
            val dlPrefix = profile.customDashCamDownloadPrefix.let { if (it.startsWith("/")) it else "/$it" }.trimEnd('/')
            val clip = DashCamClipEntity(
                tripId = trips.value.firstOrNull()?.id,
                timestampEpochMs = System.currentTimeMillis(),
                triggerReason = if (snapRes.isSuccess) "${profile.dashCamDriver.id}_SNAPSHOT" else "TELEMETRY_EVENT_BOOKMARK",
                peakDecelerationG = t.longitudinalGForce,
                hydraulicBrakeKpaAtEvent = t.hydraulicBrakeKpa,
                speedMphAtEvent = t.speedMph,
                localFront2kFilePath = if (base.isNotBlank()) "$base$dlPrefix/FRONT_${System.currentTimeMillis()}.MP4" else "PHONE_CAMERAX_FRONT",
                localRear1080pFilePath = if (base.isNotBlank()) "$base$dlPrefix/REAR_${System.currentTimeMillis()}.MP4" else null,
                localLeftCabinFilePath = null,
                localRightCabinFilePath = null,
                isTelemetryHudBurnedIn = false
            )
            repository.saveDashCamClip(clip)
            postStatus(
                snapRes.getOrElse {
                    "Bookmarked ${profile.dashCamLabel} telemetry event (sync via camera Wi-Fi once parked)."
                }
            )
        }
    }

    fun deleteDashCamClip(clip: DashCamClipEntity) {
        viewModelScope.launch { repository.deleteDashCamClip(clip) }
    }

    // =====================================================================================
    // STREAMING TIMELINE.JSON, CSV, ML KIT OCR & 4-TAB .XLSX / JSON EXPORT
    // =====================================================================================
    fun importGoogleTimelineUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val s = settings.value
            val irsRate = repository.getTaxRateForYear(Calendar.getInstance().get(Calendar.YEAR))
            runCatching {
                val result = timelineImporter.importGoogleTimelineJson(
                    uri = uri,
                    poolState = currentBatteryPoolState(),
                    irsRatePerMile = irsRate,
                    gasPricePerGal = s.manualGasFallbackPrice,
                    gasCitation = s.manualGasStationName
                )
                if (result.trips.isNotEmpty()) {
                    repository.saveTripsBulk(result.trips)
                }
                postStatus(result.summaryMessage)
            }.onFailure { err ->
                postStatus("Timeline.json import error: ${err.message}")
            }
            _isBusy.value = false
        }
    }

    fun importChargeCsvUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            runCatching {
                val res = timelineImporter.importChargingCsv(
                    uri = uri,
                    initialPool = currentBatteryPoolState(),
                    homeBaselineRate = settings.value.homeBaselineRatePerKwh
                )
                res.sessions.forEach { repository.saveChargeSession(it) }
                postStatus(res.summaryMessage)
            }.onFailure { err ->
                postStatus("Charging CSV import error: ${err.message}")
            }
            _isBusy.value = false
        }
    }

    fun processScreenshotsWithMlKitOcr(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            val parsedList = mutableListOf<MlKitReceiptAndChargeOcrEngine.ParsedOcrResult>()
            var importedCharges = 0
            var importedTrips = 0

            for (uri in uris) {
                val parsed = ocrEngine.analyzeScreenshotUri(uri)
                parsedList.add(parsed)
                when (parsed.type) {
                    MlKitReceiptAndChargeOcrEngine.DetectedScreenshotType.CHARGEPOINT_SESSION,
                    MlKitReceiptAndChargeOcrEngine.DetectedScreenshotType.NEOCHARGE_SESSION -> {
                        val kwh = parsed.extractedKwh ?: continue
                        logChargingSession(
                            stationName = "${parsed.detectedAppName} (OCR)",
                            chargerType = if (parsed.isFreeSession) ChargerType.WORK_FREE_L2 else ChargerType.HOME_NEOCHARGE_L2,
                            kwhBilledAtWall = kwh,
                            isFreeWork = parsed.isFreeSession,
                            manualPaidCostUsd = parsed.extractedCostUsd,
                            useTouAutoCalc = !parsed.isFreeSession && parsed.extractedCostUsd == null
                        )
                        importedCharges++
                    }
                    MlKitReceiptAndChargeOcrEngine.DetectedScreenshotType.GIG_DELIVERY_BATCH -> {
                        val miles = parsed.extractedMiles ?: continue
                        finishActiveOrLogTrip(
                            milesDriven = miles,
                            netKwhConsumed = max(0.2, miles / 4.1),
                            regenKwh = max(0.05, miles * 0.04),
                            startLabel = "${parsed.detectedAppName} Pickup",
                            endLabel = "${parsed.detectedAppName} Drop-off",
                            classification = TripClassification.BUSINESS,
                            businessPurpose = "${parsed.detectedAppName} delivery batch (ML Kit OCR verified)",
                            startOdo = null,
                            endOdo = null
                        )
                        importedTrips++
                    }
                    else -> Unit
                }
            }
            _ocrResults.value = parsedList
            _isBusy.value = false
            postStatus("ML Kit OCR scanned ${uris.size} screenshots -> imported $importedCharges charge sessions & $importedTrips IRS business trips.")
        }
    }

    fun exportXlsxToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val snap = repository.getFullBackupSnapshot()
            val res = exporter.exportScheduleCXlsx(uri, snap)
            _isBusy.value = false
            postStatus(res.getOrElse { "Export failed: ${it.message}" })
        }
    }

    fun exportJsonBackupToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val snap = repository.getFullBackupSnapshot()
            val res = exporter.exportFullJsonBackup(uri, snap)
            _isBusy.value = false
            postStatus(res.getOrElse { "JSON backup failed: ${it.message}" })
        }
    }

    fun exportSqliteDbBackupToUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = exporter.exportSqliteDatabaseBackup(uri, database)
            _isBusy.value = false
            postStatus(res.getOrElse { "SQLite .db export failed: ${it.message}" })
        }
    }

    fun exportJsonBackupToNetworkEndpoint(
        endpointUrl: String,
        username: String,
        passwordOrToken: String,
        dateTag: String
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.updateSettings {
                it.copy(
                    backupCustomEndpointUrl = endpointUrl.trim(),
                    backupCustomUsername = username.trim(),
                    backupCustomPasswordOrToken = passwordOrToken.trim()
                )
            }
            val snap = repository.getFullBackupSnapshot()
            val fileName = "OverBolt_FullVault_Backup_$dateTag.json"
            val res = exporter.uploadJsonBackupToNetworkEndpoint(
                endpointBaseUrl = endpointUrl,
                username = username,
                passwordOrToken = passwordOrToken,
                fileName = fileName,
                snapshot = snap
            )
            _isBusy.value = false
            postStatus(res.getOrElse { "Network backup failed: ${it.message}" })
        }
    }

    fun updateSettings(transform: (OverBoltSettings) -> OverBoltSettings) {
        viewModelScope.launch {
            repository.updateSettings(transform)
        }
    }

    fun logOdometerSnapshot(miles: Double, logType: OdometerLogType, notes: String) {
        viewModelScope.launch {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            repository.saveOdometerLog(
                OdometerLogEntity(
                    taxYear = Calendar.getInstance().get(Calendar.YEAR),
                    readingDate = dateStr,
                    odometerMiles = miles,
                    logType = logType,
                    notes = notes
                )
            )
            postStatus("Saved Schedule C odometer reading: ${String.format(Locale.US, "%.1f", miles)} mi.")
        }
    }

    // =====================================================================================
    // DYNAMIC IRS MILEAGE RATE UPDATER & MANUAL TAX RULE EDITOR
    // =====================================================================================
    fun syncLatestIrsMileageRates(
        customFeedUrlOverride: String? = null,
        recalculateExistingTrips: Boolean = true
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val resolvedFeedUrl = (customFeedUrlOverride ?: settings.value.irsRatesFeedUrl).trim()
            if (customFeedUrlOverride != null && resolvedFeedUrl != settings.value.irsRatesFeedUrl) {
                repository.updateSettings { it.copy(irsRatesFeedUrl = resolvedFeedUrl) }
            }
            val result = externalApis.fetchLatestIrsMileageRates(resolvedFeedUrl)
            result.onSuccess { syncRes ->
                var totalRecalculated = 0
                syncRes.rules.forEach { downloaded ->
                    totalRecalculated += repository.upsertTaxRuleForYear(
                        rule = TaxRuleEntity(
                            taxYear = downloaded.taxYear,
                            effectiveStartDate = downloaded.effectiveStartDate,
                            effectiveEndDate = downloaded.effectiveEndDate,
                            businessRatePerMile = downloaded.businessRatePerMile,
                            medicalMovingRatePerMile = downloaded.medicalMovingRatePerMile,
                            charityRatePerMile = downloaded.charityRatePerMile
                        ),
                        recalculateExistingTrips = recalculateExistingTrips
                    )
                }
                val newest = syncRes.rules.maxByOrNull { it.taxYear }
                val latestLabel = newest?.let {
                    "${it.taxYear}: $${String.format(Locale.US, "%.3f", it.businessRatePerMile)}/mi"
                } ?: "updated"
                val recalcMsg = if (recalculateExistingTrips && totalRecalculated > 0) {
                    " • Recalculated $totalRecalculated business trip(s)."
                } else ""
                postStatus("Synced ${syncRes.rules.size} IRS rate(s) from ${syncRes.sourceLabel} ($latestLabel)$recalcMsg")
            }.onFailure { err ->
                postStatus("IRS sync failed: ${err.message ?: "network error"}. You can still enter or edit any year manually below.")
            }
            _isBusy.value = false
        }
    }

    fun saveManualIrsMileageRule(
        taxYear: Int,
        businessRate: Double,
        medicalRate: Double,
        charityRate: Double,
        recalculateExistingTrips: Boolean = true
    ) {
        if (taxYear !in 2015..2045) {
            postStatus("Enter a valid tax year between 2015 and 2045.")
            return
        }
        if (businessRate !in 0.10..5.00 || medicalRate !in 0.05..5.00 || charityRate !in 0.05..5.00) {
            postStatus("Enter valid mileage rates in dollars per mile (e.g. 0.725).")
            return
        }
        viewModelScope.launch {
            val recalcCount = repository.upsertTaxRuleForYear(
                rule = TaxRuleEntity(
                    taxYear = taxYear,
                    effectiveStartDate = "$taxYear-01-01",
                    effectiveEndDate = "$taxYear-12-31",
                    businessRatePerMile = businessRate,
                    medicalMovingRatePerMile = medicalRate,
                    charityRatePerMile = charityRate
                ),
                recalculateExistingTrips = recalculateExistingTrips
            )
            val recalcNote = if (recalculateExistingTrips && recalcCount > 0) {
                " • Recalculated $recalcCount business trip(s)."
            } else ""
            postStatus(
                "Saved IRS $taxYear rule ($${String.format(Locale.US, "%.3f", businessRate)}/mi business)$recalcNote"
            )
        }
    }

    fun deleteIrsMileageRule(rule: TaxRuleEntity) {
        viewModelScope.launch {
            repository.deleteTaxRule(rule)
            postStatus("Removed IRS ${rule.taxYear} mileage rule.")
        }
    }

    // =====================================================================================
    // GITHUB RELEASES UPDATE CHECKER & OFFLINE HANDBOOK PDF EXPORTER
    // =====================================================================================
    /**
     * Checks GitHub Releases API for the newest OverBolt OS build (including the rolling
     * `latest` pre-release published on every push to main). Never requests or triggers
     * `REQUEST_INSTALL_PACKAGES`; instead returns verified browser links for compliant updates.
     */
    fun checkForGitHubUpdates(repoSlugInput: String) {
        viewModelScope.launch {
            val rawCandidate = repoSlugInput.trim().ifBlank { defaultBuildGithubRepo }
            val normalized = githubUpdater.normalizeRepoSlug(rawCandidate)
            if (normalized == null) {
                val msg = "Enter a GitHub repo as owner/repo (e.g. yourname/Overbolt-OS-Bolt-EV)."
                _githubUpdateState.value = GitHubUpdateUiState.Error(msg)
                postStatus(msg)
                return@launch
            }
            // Persist the user's chosen repo (or fork) so future checks are 1-tap
            repository.updateSettings { it.copy(githubUpdateRepoSlug = normalized) }
            _apkInstallError.value = null
            _githubUpdateState.value = GitHubUpdateUiState.Checking
            val result = githubUpdater.checkLatestRelease(
                rawRepoSlug = normalized,
                currentVersionCode = currentAppVersionCode,
                currentVersionName = currentAppVersionName
            )
            result.onSuccess { info ->
                _githubUpdateState.value = GitHubUpdateUiState.Success(info)
                postStatus(
                    when {
                        info.isUpdateAvailable -> "Update found on GitHub: ${info.releaseTitle}"
                        info.isRemoteOlderThanInstalled ->
                            "GitHub latest (${info.remoteVersionCode}) is older than this phone ($currentAppVersionCode) — push latest workflow."
                        else -> "OverBolt OS is up to date (${info.releaseTitle})."
                    }
                )
            }.onFailure { err ->
                val msg = err.message ?: "Unable to reach GitHub Releases."
                _githubUpdateState.value = GitHubUpdateUiState.Error(msg)
                postStatus("Update check failed: $msg")
            }
        }
    }

    /**
     * Downloads the selected GitHub Release `.apk` directly into app cache with live 0..100%
     * progress and hands it to Android's native Package Installer via `FileProvider` for an
     * in-place update (preserving all Room trips, charges, and settings).
     */
    fun downloadAndInstallGitHubApk(apkUrl: String, fileName: String) {
        if (_apkDownloadProgress.value != null) return
        viewModelScope.launch {
            _apkDownloadProgress.value = 0
            _downloadedUpdateApkFile.value = null
            _apkInstallError.value = null
            val app = getApplication<Application>()
            val downloadResult = githubUpdater.downloadApkToCache(
                context = app,
                apkUrl = apkUrl,
                fileName = fileName,
                onProgress = { pct -> _apkDownloadProgress.value = pct }
            )
            _apkDownloadProgress.value = null
            downloadResult.onSuccess { apkFile ->
                _downloadedUpdateApkFile.value = apkFile
                val installResult = githubUpdater.launchSystemApkInstaller(app, apkFile)
                installResult.onSuccess { msg ->
                    _apkInstallError.value = null
                    postStatus(msg)
                }.onFailure { err ->
                    val errMsg = err.message ?: "Unable to launch package installer."
                    _apkInstallError.value = errMsg
                    postStatus("Installer launch failed: $errMsg")
                }
            }.onFailure { err ->
                val errMsg = err.message ?: "network error"
                _apkInstallError.value = "APK download failed: $errMsg"
                postStatus("APK download failed: $errMsg")
            }
        }
    }

    /**
     * Re-triggers Android's package installer for an already-downloaded update APK (handy right
     * after enabling Android's one-time "Allow from this source" toggle).
     */
    fun installCachedUpdateApk() {
        val file = _downloadedUpdateApkFile.value
        if (file == null || !file.exists()) {
            postStatus("No cached update APK found — tap Download & Install first.")
            return
        }
        val res = githubUpdater.launchSystemApkInstaller(getApplication(), file)
        res.onSuccess { msg ->
            _apkInstallError.value = null
            postStatus(msg)
        }.onFailure { err ->
            val errMsg = err.message ?: "Unable to launch package installer."
            _apkInstallError.value = errMsg
            postStatus("Installer launch failed: $errMsg")
        }
    }

    /**
     * Opens a verified https:// URL (GitHub Release page or browser APK download) using a
     * zero-permission Android `ACTION_VIEW` intent.
     */
    fun openExternalUrlInBrowser(url: String, label: String = "link") {
        if (!url.startsWith("https://")) {
            postStatus("Blocked non-HTTPS URL for $label.")
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            getApplication<Application>().startActivity(intent)
        }.onFailure { err ->
            postStatus("Could not open browser for $label: ${err.message}")
        }
    }

    /**
     * Streams the bundled, up-to-date OverBolt OS Illustrated Handbook PDF
     * (`assets/OverBolt_OS_Showcase.pdf`) to the user's chosen Storage Access Framework URI
     * (Downloads, Files, or Google Drive) with zero storage permissions and 100% offline support.
     */
    fun exportHandbookPdfToUri(destinationUri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    app.assets.open("OverBolt_OS_Showcase.pdf").use { input ->
                        app.contentResolver.openOutputStream(destinationUri)?.use { output ->
                            input.copyTo(output)
                        } ?: error("Could not open output stream for selected PDF destination.")
                    }
                }
            }
            _isBusy.value = false
            res.onSuccess {
                postStatus("Saved OverBolt OS Illustrated Handbook PDF successfully!")
            }.onFailure { err ->
                postStatus("Could not save Handbook PDF: ${err.message}")
            }
        }
    }

    /**
     * Streams the bundled Gemini Neon Live-Camera Hardware Coach & Disaster-Prevention PDF
     * (`assets/OverBolt_OS_Gemini_Neon_Live_Camera_Hardware_Coach.pdf`) via zero-permission SAF.
     */
    fun exportNeonHardwareCoachPdfToUri(destinationUri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    app.assets.open("OverBolt_OS_Gemini_Neon_Live_Camera_Hardware_Coach.pdf").use { input ->
                        app.contentResolver.openOutputStream(destinationUri)?.use { output ->
                            input.copyTo(output)
                        } ?: error("Could not open output stream for selected PDF destination.")
                    }
                }
            }
            _isBusy.value = false
            res.onSuccess {
                postStatus("Saved Gemini Neon Live-Camera Hardware Coach PDF successfully!")
            }.onFailure { err ->
                postStatus("Could not save Gemini Neon Hardware Coach PDF: ${err.message}")
            }
        }
    }

    /**
     * Reads the bundled plain-text Gemini Neon Live-Camera System Prompt so the user can copy
     * and paste it directly into Gemini Neon in 1 tap on their phone.
     */
    fun readBundledNeonLivePromptText(): String {
        return runCatching {
            getApplication<Application>().assets
                .open("GEMINI_NEON_LIVE_CAMERA_HARDWARE_PROMPT.txt")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }.getOrElse { "" }
    }

    // =====================================================================================
    // FLSA PRE-SHIFT TIMEWARP AUDIT & PRIVATE CUSTODY EVIDENCE VAULT ACTIONS
    // =====================================================================================

    /**
     * Arms the pre-shift Timewarp audit (`T0` arrival timestamp) on both the in-app watch
     * simulator and the physical Amazfit Balance 2 loopback bridge (`GET /api/watch/shift-state`).
     */
    fun armWorkShift(siteLabel: String? = null) {
        val site = (siteLabel ?: settings.value.workGeofenceSiteLabel).trim().ifBlank { "WORK_SITE_PRIMARY" }
        watchBridgeServer.armWorkShiftOnGeofenceArrival(site = site)
        postStatus("Work shift armed ($site) • T0 arrival stamped for watch audit.")
    }

    /**
     * Stamps `T1` ChargePoint L2 plug-in timestamp onto the currently armed work shift so the
     * pre-shift audit is anchored by an independent hardware charging event.
     */
    fun recordWorkChargePlugIn(chargeSessionId: String? = null) {
        watchBridgeServer.recordWorkChargePlugIn(chargeSessionId = chargeSessionId)
        postStatus("Work ChargePoint plug-in (T1) stamped onto armed shift audit.")
    }

    /**
     * Enriches a live watch or in-app simulator shift audit with the user's configured FLSA
     * base rate + shift differential, persists it to Room `shift_audit_logs`, and clears the
     * armed shift flag.
     */
    fun saveWatchShiftAudit(rawLog: ShiftAuditLogEntity) {
        viewModelScope.launch {
            val s = settings.value
            val enriched = CustodyAndTimewarpBackfillEngine.enrichShiftWithFlsaMath(
                raw = rawLog.copy(
                    geofenceSite = rawLog.geofenceSite.ifBlank { s.workGeofenceSiteLabel }
                ),
                baseHourlyRate = s.flsaBaseHourlyRateUsd,
                shiftDiffRate = s.flsaShiftDiffRateUsd
            )
            repository.upsertShiftAudit(enriched)
            watchBridgeServer.clearArmedWorkShift()
            postStatus(
                "Saved FLSA Shift Audit: ${enriched.totalUnpaidSeconds}s unpaid " +
                    "(1.5x OT $${String.format(Locale.US, "%.2f", enriched.flsaOvertime15xOwedUsd)} • " +
                    "2x Liq $${String.format(Locale.US, "%.2f", enriched.flsaLiquidated2xOwedUsd)})."
            )
        }
    }

    fun deleteShiftAudit(log: ShiftAuditLogEntity) {
        viewModelScope.launch {
            repository.deleteShiftAudit(log)
            postStatus("Removed shift audit (${log.shiftDate}).")
        }
    }

    fun updateFlsaShiftConfig(siteLabel: String, baseRateUsd: Double, diffRateUsd: Double) {
        viewModelScope.launch {
            val cleanSite = siteLabel.trim().ifBlank { "WORK_SITE_PRIMARY" }
            val safeBase = baseRateUsd.coerceIn(0.0, 500.0)
            val safeDiff = diffRateUsd.coerceIn(0.0, 100.0)
            repository.updateSettings {
                it.copy(
                    workGeofenceSiteLabel = cleanSite,
                    flsaBaseHourlyRateUsd = safeBase,
                    flsaShiftDiffRateUsd = safeDiff
                )
            }
            postStatus(
                "Saved FLSA Audit config: $cleanSite • Base $${String.format(Locale.US, "%.2f", safeBase)}/hr + $${String.format(Locale.US, "%.2f", safeDiff)}/hr diff."
            )
        }
    }

    /**
     * Reconstructs historical unpaid pre-shift records (`isHistoricalBackfill = 1`) from saved
     * free workplace ChargePoint sessions using empirical medians from live watch logs.
     */
    fun backfillHistoricalShiftsFromChargeSessions() {
        viewModelScope.launch {
            _isBusy.value = true
            val s = settings.value
            val sessions = chargeSessions.value
            val existing = repository.getAllShiftAuditsOnce()
            val dist = CustodyAndTimewarpBackfillEngine.computeEmpiricalDistributions(existing)
            val generated = CustodyAndTimewarpBackfillEngine.backfillFromWorkplaceChargeSessions(
                chargeSessions = sessions,
                existingShiftLogs = existing,
                distribution = dist,
                baseHourlyRate = s.flsaBaseHourlyRateUsd,
                shiftDiffRate = s.flsaShiftDiffRateUsd,
                geofenceSite = s.workGeofenceSiteLabel
            )
            if (generated.isNotEmpty()) {
                repository.upsertShiftAudits(generated)
                postStatus("Backfilled ${generated.size} historical shift(s) from workplace ChargePoint sessions.")
            } else {
                postStatus("No new workplace free ChargePoint sessions available to backfill.")
            }
            _isBusy.value = false
        }
    }

    /**
     * Imports a user's private local Custody / Anchor JSON file via Android's zero-permission
     * Storage Access Framework (SAF) into Room `custody_day_records` with SHA-256 verification.
     */
    fun importPrivateCustodyJsonUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val jsonText = getApplication<Application>().contentResolver
                        .openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: error("Could not read selected JSON file.")
                    CustodyAndTimewarpBackfillEngine.parseCustodyRecordsFromJson(jsonText)
                }
            }
            result.onSuccess { records ->
                if (records.isEmpty()) {
                    postStatus("No valid custody day records found in selected JSON.")
                } else {
                    repository.upsertCustodyDays(records)
                    postStatus("Imported ${records.size} SHA-256 verified custody day record(s) into local Room vault.")
                }
            }.onFailure { err ->
                postStatus("Custody JSON import failed: ${err.message}")
            }
            _isBusy.value = false
        }
    }

    /**
     * Saves a clean, PII-free JSON template file via SAF so the user can populate their private
     * custody calendar locally without ever placing personal info in source code.
     */
    fun exportSampleCustodyTemplateUri(destinationUri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val template = CustodyAndTimewarpBackfillEngine.buildSamplePrivateCustodyJsonTemplate()
                    getApplication<Application>().contentResolver
                        .openOutputStream(destinationUri)
                        ?.bufferedWriter()
                        ?.use { it.write(template) }
                        ?: error("Could not open destination file.")
                }
            }
            res.onSuccess {
                postStatus("Saved blank Private Custody JSON template.")
            }.onFailure { err ->
                postStatus("Template export failed: ${err.message}")
            }
        }
    }

    fun saveManualCustodyDay(
        dateIso: String,
        overnightCustodian: String,
        residenceTag: String,
        scheduleRegime: String,
        hadSchoolTransport: Boolean,
        hadTherapySession: Boolean,
        hadMedicalDental: Boolean,
        hadEnrichmentActivity: Boolean,
        summaryNotes: String
    ) {
        val record = CustodyAndTimewarpBackfillEngine.createManualCustodyDay(
            dateIso = dateIso,
            overnightCustodian = overnightCustodian,
            residenceTag = residenceTag,
            scheduleRegime = scheduleRegime,
            hadSchoolTransport = hadSchoolTransport,
            hadTherapySession = hadTherapySession,
            hadMedicalDental = hadMedicalDental,
            hadEnrichmentActivity = hadEnrichmentActivity,
            summaryNotes = summaryNotes
        )
        if (record == null) {
            postStatus("Enter a valid date in YYYY-MM-DD format (e.g. 2026-12-14).")
            return
        }
        viewModelScope.launch {
            repository.upsertCustodyDay(record)
            postStatus("Logged SHA-256 verified custody day (${record.dateIso} • ${record.overnightCustodian}).")
        }
    }

    // =====================================================================================
    // OVERBOLT OS v2.0 — POTHOLE IMU, AAC TTS, ESP32 LOANER/BLIZZARD, UNIVERSAL BUNDLE & PDF
    // =====================================================================================

    fun togglePotholeLogger() {
        if (_isPotholeLoggerActive.value) {
            potholeMonitor.stop()
            _isPotholeLoggerActive.value = false
            postStatus("200Hz Z-Axis Pothole Logger stopped.")
        } else {
            val started = potholeMonitor.start()
            _isPotholeLoggerActive.value = started
            postStatus(
                if (started) "200Hz Z-Axis Pothole Logger ACTIVE (>= 2.2G spike detection)."
                else "Linear acceleration sensor unavailable on this device."
            )
        }
    }

    fun clearPotholeEvents() {
        _potholeEvents.value = emptyList()
        postStatus("Cleared logged pothole impact events.")
    }

    fun speakAacPhrase(phrase: String) {
        audioCoach.speakWithAudioDucking(phrase)
        postStatus("AAC Spoken: \"$phrase\"")
    }

    fun triggerLostKeyLoanerUnlock() {
        triggerEsp32Action("/api/loaner-unlock", "ESP32 Lost-Key Loaner Unlock (25s Start Window)")
    }

    fun triggerBlizzardTwoCycleDefrost() {
        triggerEsp32Action("/api/blizzard-cycle", "ESP32 2-Cycle Blizzard Scheduler (Now + 19m)")
    }

    fun exportMasterBundleV2Uri(destinationUri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val snapshot = repository.getFullBackupSnapshot()
            val res = universalImportExport.exportMasterBundleV2(destinationUri, snapshot)
            _isBusy.value = false
            postStatus(res.getOrElse { "Schema v2.0 export failed: ${it.message}" })
        }
    }

    fun exportMre90214PdfUri(destinationUri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val snapshot = repository.getFullBackupSnapshot()
            val res = universalImportExport.exportMre90214CertifiedPdf(destinationUri, snapshot)
            _isBusy.value = false
            postStatus(res.getOrElse { "MRE 902(14) PDF export failed: ${it.message}" })
        }
    }

    fun dryRunValidateMasterBundleUri(uri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = getApplication<Application>().contentResolver
                        .openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: error("Unable to read selected .overbolt.json file.")
                    universalImportExport.dryRunValidateMasterBundle(raw)
                }.getOrElse { err ->
                    OverBoltUniversalImportExportEngine.DryRunImportReport(
                        schemaVersionDetected = "ERROR",
                        signatureStatus = "READ_ERROR",
                        tripsReady = 0,
                        chargeSessionsReady = 0,
                        shiftAuditsReady = 0,
                        custodyDaysReady = 0,
                        hasVehicleBaseline = false,
                        warnings = listOf(err.message ?: "Unknown file read error"),
                        parsedBundle = null
                    )
                }
            }
            _dryRunImportReport.value = report
            _isBusy.value = false
            postStatus(
                "Dry-Run Complete (Schema ${report.schemaVersionDetected} • ${report.signatureStatus}): " +
                    "${report.tripsReady} trips, ${report.chargeSessionsReady} charges, ${report.shiftAuditsReady} shifts, ${report.custodyDaysReady} custody days."
            )
        }
    }

    fun commitPendingMasterBundleImport() {
        val bundle = _dryRunImportReport.value?.parsedBundle ?: return
        viewModelScope.launch {
            _isBusy.value = true
            if (bundle.trips.isNotEmpty()) repository.saveTripsBulk(bundle.trips)
            bundle.chargeSessions.forEach { repository.saveChargeSession(it) }
            if (bundle.shiftAudits.isNotEmpty()) repository.upsertShiftAudits(bundle.shiftAudits)
            if (bundle.custodyDays.isNotEmpty()) repository.upsertCustodyDays(bundle.custodyDays)
            bundle.baseline?.let { repository.saveVehicleBaseline(it) }
            _dryRunImportReport.value = null
            _isBusy.value = false
            postStatus(
                "Committed Master Bundle into Room SQLite (${bundle.trips.size} trips, ${bundle.chargeSessions.size} charges, ${bundle.shiftAudits.size} shifts, ${bundle.custodyDays.size} custody days)."
            )
        }
    }

    fun clearDryRunImportReport() {
        _dryRunImportReport.value = null
    }

    fun toggleTimingFirewallGate(gateId: String) {
        viewModelScope.launch {
            val current = OverBoltDriverSafetyAndCareEngine.parseTimingFirewallGates(settings.value.timingFirewallChecklistJson)
            val updated = current.map { if (it.id == gateId) it.copy(completed = !it.completed) else it }
            repository.updateSettings {
                it.copy(timingFirewallChecklistJson = OverBoltDriverSafetyAndCareEngine.serializeTimingFirewallGates(updated))
            }
        }
    }

    fun addTimingFirewallGate(title: String) {
        val clean = title.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val current = OverBoltDriverSafetyAndCareEngine.parseTimingFirewallGates(settings.value.timingFirewallChecklistJson)
            val updated = current + TimingFirewallGateItem(
                id = "gate_${System.currentTimeMillis()}",
                title = clean,
                completed = false
            )
            repository.updateSettings {
                it.copy(timingFirewallChecklistJson = OverBoltDriverSafetyAndCareEngine.serializeTimingFirewallGates(updated))
            }
            postStatus("Added custom Timing Firewall gate (stored locally only).")
        }
    }

    fun removeTimingFirewallGate(gateId: String) {
        viewModelScope.launch {
            val current = OverBoltDriverSafetyAndCareEngine.parseTimingFirewallGates(settings.value.timingFirewallChecklistJson)
            val updated = current.filterNot { it.id == gateId }
            repository.updateSettings {
                it.copy(timingFirewallChecklistJson = OverBoltDriverSafetyAndCareEngine.serializeTimingFirewallGates(updated))
            }
        }
    }

    // =====================================================================================
    // WATCH CONNECTIVITY SELF-TEST & LOW-POWER GEOFENCE / BLUETOOTH AUTO-TRIP CONTROLS
    // =====================================================================================

    fun verifyWatchBridgeLoopback() {
        viewModelScope.launch {
            if (!settings.value.watchBridgeEnabled) {
                repository.updateSettings { it.copy(watchBridgeEnabled = true) }
                watchBridgeServer.start(settings.value.watchBridgePort)
            }
            val res = watchBridgeServer.runLoopbackSelfTest()
            res.onSuccess { msg ->
                postStatus(msg)
            }.onFailure { err ->
                postStatus("Watch Bridge loopback test failed: ${err.message}")
            }
        }
    }

    fun recordWatchSimulatorReceipt(endpoint: String, summary: String) {
        watchBridgeServer.recordExternalReceipt(
            source = "WATCH_SIMULATOR",
            method = "SIM",
            endpoint = endpoint,
            statusCode = 200,
            isCommand = true,
            summary = summary
        )
    }

    fun refreshAutoTripPermissions() {
        autoTripCoordinator.syncWithSettings(settings.value)
    }

    fun pinGeofenceTag(
        label: String,
        role: GeofenceTagRole,
        radiusMeters: Int = 85,
        manualLat: Double? = null,
        manualLng: Double? = null
    ) {
        val cleanLabel = label.trim()
        if (cleanLabel.isBlank()) {
            postStatus("Enter a label for your geofence tag (e.g. Primary Workplace or Home Driveway).")
            return
        }
        val coords = if (manualLat != null && manualLng != null) {
            manualLat to manualLng
        } else {
            autoTripCoordinator.resolveCurrentCoordinates()
        }
        if (coords == null || !AutoTripAndGeofenceCoordinator.isValidCoordinate(coords.first, coords.second)) {
            postStatus("Grant Location permission (or enter valid non-zero Lat/Lng) so OverBolt can pin this geofence anchor.")
            return
        }
        viewModelScope.launch {
            val current = AutoTripAndGeofenceCoordinator.parseGeofenceTags(settings.value.savedGeofenceTagsJson)
            val newTag = SavedGeofenceTag(
                id = "geo_${System.currentTimeMillis()}",
                label = cleanLabel,
                role = role,
                latitude = coords.first,
                longitude = coords.second,
                radiusMeters = radiusMeters.coerceIn(25, 1500)
            )
            val updated = AutoTripAndGeofenceCoordinator.upsertGeofenceTag(current, newTag)
            repository.updateSettings { s ->
                val syncedSite = if (role == GeofenceTagRole.WORK) cleanLabel else s.workGeofenceSiteLabel
                s.copy(
                    savedGeofenceTagsJson = AutoTripAndGeofenceCoordinator.serializeGeofenceTags(updated),
                    workGeofenceSiteLabel = syncedSite
                )
            }
            postStatus("Pinned local Geofence Tag '$cleanLabel' (${role.displayTitle}, ${newTag.radiusMeters}m radius).")
        }
    }

    fun removeGeofenceTag(tagId: String) {
        viewModelScope.launch {
            val current = AutoTripAndGeofenceCoordinator.parseGeofenceTags(settings.value.savedGeofenceTagsJson)
            val updated = current.filterNot { it.id == tagId }
            repository.updateSettings {
                it.copy(savedGeofenceTagsJson = AutoTripAndGeofenceCoordinator.serializeGeofenceTags(updated))
            }
            postStatus("Removed geofence tag.")
        }
    }

    fun startManualBackgroundTripNow() {
        autoTripCoordinator.startManualAutoTripCapture()
        postStatus("Started background auto-trip capture.")
    }

    fun finishBackgroundTripImmediately() {
        autoTripCoordinator.finishActiveAutoTripNow()
    }

    private suspend fun persistPool(pool: FifoEnergyAndTaxArbitrageEngine.BatteryCostPoolState) {
        repository.updateSettings { s ->
            s.copy(
                poolCurrentKwh = pool.currentStoredKwh,
                poolPaidDollars = pool.totalPaidDollarsInPack,
                poolFreeSubsidyDollars = pool.totalFreeWorkSubsidyDollarsInPack,
                poolFreePercent = pool.freeElectronPercentage
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        autoTripCoordinator.release()
        potholeMonitor.stop()
        securityCoordinator.release()
        watchBridgeServer.stop()
        obdClient.disconnect()
        audioCoach.release()
    }
}
