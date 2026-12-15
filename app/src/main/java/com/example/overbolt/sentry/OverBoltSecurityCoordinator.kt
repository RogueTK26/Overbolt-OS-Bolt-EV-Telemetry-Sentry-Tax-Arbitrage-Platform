package com.example.overbolt.sentry

import android.content.Context
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import com.example.overbolt.dashcam.IiweyDashCamClient
import com.example.overbolt.data.local.*
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.data.repository.OverBoltRepository
import com.example.overbolt.network.WeatherFrostAndExternalApisClient
import com.example.overbolt.obd.BoltLiveTelemetry
import com.example.overbolt.obd.ScannedBleDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — UNIFIED SENTRY, HIGH-BANDWIDTH DATA, PASSENGER CARE & TRAFFIC STOP ENGINE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Why did we put all four security & cabin modes into this Coordinator class instead of
 * stuffing 800 more lines into `OverBoltViewModel`?
 *   Keeping `OverBoltViewModel` focused on UI state while delegating camera pipelines,
 *   bandwidth gating, sensor alarms, Guest DJ audio, and Traffic Stop broadcasts here keeps
 *   the architecture modular, testable, and easy to fork!
 *
 * What this coordinator orchestrates together:
 *   1. Global High-Bandwidth Data Mode (`bandwidthController`) -> Decides Wi-Fi vs Unlimited SIM.
 *   2. Adaptive Sentry Mode (`sensorMonitor` + `cameraEngine` + `alertDispatcher`) -> Combines
 *      motion, accelerometer shock, GPS tow drift, OBD2 >1 mph speed, Family Pass / Trusted BLE
 *      false-positive shielding, and ESP32-S3 zero-power key-fob lockout.
 *   3. Passenger Care & Guest Audio (`careAudioController`) -> Manages the full-screen climate/pet/
 *      passenger dash overlay plus either Spare-Phone QR Guest DJ or Guided Bluetooth handoff.
 *   4. Police Traffic Stop Mode (`socialDispatcher` + `cameraEngine` + Biometric unlock guard) ->
 *      Locks the dashboard placard, shows the public QR livestream link, posts to enabled social
 *      APIs in parallel, uploads pre-stop + continuous evidence clips, and supports a benign
 *      Practice Test Mode drill so you can verify everything safely before ever needing it.
 */
class OverBoltSecurityCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val repository: OverBoltRepository,
    private val externalApis: WeatherFrostAndExternalApisClient,
    private val dashCamClient: IiweyDashCamClient,
    private val settingsProvider: () -> OverBoltSettings,
    private val telemetryProvider: () -> BoltLiveTelemetry,
    private val discoveredBleProvider: () -> List<ScannedBleDevice>,
    private val onStatusBanner: (String) -> Unit
) {
    val bandwidthController = SentryBandwidthController(context)
    val alertDispatcher = SentryAlertDispatcher()
    val socialDispatcher = SocialBroadcastDispatcher()
    val careAudioController = PassengerCareAudioController(context, scope)

    val sensorMonitor = SentrySensorAndGuardMonitor(
        context = context,
        onShockOrTiltDetected = { deltaG ->
            if (settingsProvider().sentryArmed) {
                triggerTheftEmergency(
                    trigger = SentryTriggerType.ACCEL_SHOCK_TILT,
                    detail = "Vehicle bump/tilt detected (${String.format(Locale.US, "%.2f", deltaG)}G)"
                )
            }
        },
        onGeofenceDriftDetected = { driftM, lat, lon ->
            if (settingsProvider().sentryArmed) {
                triggerTheftEmergency(
                    trigger = SentryTriggerType.GPS_DRIFT_TOW,
                    detail = "Parked GPS geofence drift (${String.format(Locale.US, "%.0f", driftM)}m — possible tow!)",
                    overrideLat = lat,
                    overrideLon = lon
                )
            }
        }
    )

    val cameraEngine = SentryAndTrafficCameraEngine(
        context = context,
        scope = scope,
        onMotionDetected = { score ->
            handleCameraMotionEvent(score)
        },
        onVideoSegmentFinalized = { file, isTrafficStop ->
            if (isTrafficStop) {
                uploadTrafficStopVideoSegment(file)
            } else {
                uploadSentryTheftVideoClip(file)
            }
        }
    )

    // Reactive UI StateFlows
    val hardwareGuardState: StateFlow<SentryHardwareGuardState> = sensorMonitor.state
    val cameraPipelineState: StateFlow<CameraPipelineState> = cameraEngine.state
    val careAudioState: StateFlow<PassengerCareAudioState> = careAudioController.state

    private val _networkSnapshot = MutableStateFlow(
        runCatching { bandwidthController.inspectNetwork() }
            .getOrElse { NetworkTransportSnapshot(false, false, false, "Offline") }
    )
    val networkSnapshot: StateFlow<NetworkTransportSnapshot> = _networkSnapshot.asStateFlow()

    private val _sentryDashPlacardVisible = MutableStateFlow(false)
    val sentryDashPlacardVisible: StateFlow<Boolean> = _sentryDashPlacardVisible.asStateFlow()

    private val _careDashOverlayVisible = MutableStateFlow(false)
    val careDashOverlayVisible: StateFlow<Boolean> = _careDashOverlayVisible.asStateFlow()

    private val _trafficStopOverlayVisible = MutableStateFlow(false)
    val trafficStopOverlayVisible: StateFlow<Boolean> = _trafficStopOverlayVisible.asStateFlow()

    private val _armCountdownSeconds = MutableStateFlow(0)
    val armCountdownSeconds: StateFlow<Int> = _armCountdownSeconds.asStateFlow()

    private val _liveViewActive = MutableStateFlow(false)
    val liveViewActive: StateFlow<Boolean> = _liveViewActive.asStateFlow()

    private val _trafficStopElapsedSeconds = MutableStateFlow(0L)
    val trafficStopElapsedSeconds: StateFlow<Long> = _trafficStopElapsedSeconds.asStateFlow()

    private val _trafficStopSocialResults = MutableStateFlow<List<SocialPostResult>>(emptyList())
    val trafficStopSocialResults: StateFlow<List<SocialPostResult>> = _trafficStopSocialResults.asStateFlow()

    private val _trafficStopSegmentsUploaded = MutableStateFlow(0)
    val trafficStopSegmentsUploaded: StateFlow<Int> = _trafficStopSegmentsUploaded.asStateFlow()

    private val _trafficStopPreStopUploaded = MutableStateFlow(0)
    val trafficStopPreStopUploaded: StateFlow<Int> = _trafficStopPreStopUploaded.asStateFlow()

    private val _trafficStopIiweyQueued = MutableStateFlow(0)
    val trafficStopIiweyQueued: StateFlow<Int> = _trafficStopIiweyQueued.asStateFlow()

    private var activeTrafficStopSessionId: Long? = null
    private var armCountdownJob: Job? = null
    private var periodicSnapshotJob: Job? = null
    private var trafficStopTimerJob: Job? = null
    private var lastObdMovementTriggerMs = 0L

    init {
        scope.launch {
            refreshDiagnostics()
        }
    }

    fun refreshDiagnostics() {
        runCatching { _networkSnapshot.value = bandwidthController.inspectNetwork() }
        runCatching {
            sensorMonitor.readPhoneBatteryAndThermal(
                bolt12vVolts = telemetryProvider().aux12vVolts,
                wirelessChargingGuard = settingsProvider().wirelessChargingThermalGuard
            )
        }
        runCatching { careAudioController.refreshAudioState() }
        runCatching { cameraEngine.refreshPreStopBufferCount() }
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView?, useFront: Boolean = false) {
        val s = settingsProvider()
        cameraEngine.updateMotionConfig(
            enabled = s.sentryArmed,
            sensitivity = s.motionSensitivity,
            cooldownSeconds = s.motionCooldownSeconds
        )
        cameraEngine.bindCamera(lifecycleOwner, previewView, useFront)
    }

    fun observeLiveObdTelemetry(t: BoltLiveTelemetry) {
        val s = settingsProvider()
        sensorMonitor.readPhoneBatteryAndThermal(t.aux12vVolts, s.wirelessChargingThermalGuard)
        if (s.sentryArmed && t.speedMph > 1.0 && !t.isSafetySimulationActive) {
            val now = System.currentTimeMillis()
            if (now - lastObdMovementTriggerMs > 30_000L) {
                lastObdMovementTriggerMs = now
                triggerTheftEmergency(
                    trigger = SentryTriggerType.OBD_SPEED_MOVEMENT,
                    detail = "Vgate OBD2 vehicle movement detected (${String.format(Locale.US, "%.1f", t.speedMph)} mph while armed!)"
                )
            }
        }
    }

    // =====================================================================================
    // GLOBAL HIGH-BANDWIDTH DATA MODE
    // =====================================================================================
    fun setHighBandwidthMode(enabled: Boolean) {
        scope.launch {
            repository.updateSettings { it.copy(highBandwidthModeEnabled = enabled) }
            _networkSnapshot.value = bandwidthController.inspectNetwork()
            onStatusBanner(
                if (enabled) "High-Bandwidth Unlimited SIM Mode ON — Live View/Listen & instant cellular sync unlocked."
                else "Wi-Fi-First Conservative Mode ON — routine media waits for Wi-Fi; emergencies still go through."
            )
        }
    }

    fun resetMonthlyCellularCounter() {
        scope.launch {
            repository.updateSettings { it.copy(monthlyCellularBytesUsed = 0L) }
            onStatusBanner("Reset monthly cellular priority data meter to 0.00 GB.")
        }
    }

    fun toggleLiveViewListen() {
        val currentlyOn = _liveViewActive.value
        if (currentlyOn) {
            _liveViewActive.value = false
            onStatusBanner("Live View / Listen closed.")
            return
        }
        val (allowed, reason) = bandwidthController.isLiveViewAllowedNow(settingsProvider())
        if (!allowed) {
            onStatusBanner(reason)
            return
        }
        _liveViewActive.value = true
        onStatusBanner("Live View / Listen active ($reason).")
    }

    // =====================================================================================
    // ADAPTIVE SENTRY MODE, FAMILY PASS & ZERO-POWER KEY FOB LOCKOUT
    // =====================================================================================
    fun setSentryDashPlacardVisible(visible: Boolean) {
        _sentryDashPlacardVisible.value = visible
    }

    fun armSentry(carOnDeliveryPlacard: Boolean, skipCountdown: Boolean = false) {
        armCountdownJob?.cancel()
        val s = settingsProvider()
        val guard = sensorMonitor.readPhoneBatteryAndThermal(telemetryProvider().aux12vVolts, s.wirelessChargingThermalGuard)
        if (guard.safetyPauseReason != null) {
            onStatusBanner(guard.safetyPauseReason)
            return
        }
        if (skipCountdown || carOnDeliveryPlacard) {
            completeSentryArming(carOnDeliveryPlacard)
            return
        }
        armCountdownJob = scope.launch {
            for (sec in 20 downTo 1) {
                _armCountdownSeconds.value = sec
                delay(1000L)
            }
            _armCountdownSeconds.value = 0
            completeSentryArming(false)
        }
    }

    fun cancelArmCountdown() {
        armCountdownJob?.cancel()
        _armCountdownSeconds.value = 0
    }

    private fun completeSentryArming(carOnDelivery: Boolean) {
        scope.launch {
            val s = settingsProvider()
            repository.updateSettings {
                it.copy(sentryArmed = true, carOnDeliveryMode = carOnDelivery)
            }
            sensorMonitor.startMonitoring(s.shockThresholdG, s.geofenceRadiusMeters)
            cameraEngine.updateMotionConfig(true, s.motionSensitivity, s.motionCooldownSeconds)
            if (carOnDelivery) {
                _sentryDashPlacardVisible.value = true
            }
            startPeriodicSnapshotLoop()
            onStatusBanner(
                if (carOnDelivery) "Sentry Mode ARMED (Car-On Delivery Dash Placard active)."
                else "Adaptive Sentry Mode ARMED (Motion + GPS Drift + Shock + OBD2 Speed)."
            )
        }
    }

    fun disarmSentry(enteredPin: String? = null): Boolean {
        val s = settingsProvider()
        if (enteredPin != null && s.sentryDisarmPin.isNotBlank() && enteredPin.trim() != s.sentryDisarmPin.trim()) {
            onStatusBanner("Incorrect Sentry PIN.")
            return false
        }
        armCountdownJob?.cancel()
        _armCountdownSeconds.value = 0
        periodicSnapshotJob?.cancel()
        sensorMonitor.stopMonitoring()
        cameraEngine.updateMotionConfig(false, s.motionSensitivity, s.motionCooldownSeconds)
        _sentryDashPlacardVisible.value = false
        scope.launch {
            repository.updateSettings { it.copy(sentryArmed = false, carOnDeliveryMode = false) }
            onStatusBanner("Sentry Mode disarmed.")
        }
        return true
    }

    fun grantFamilyPass(minutes: Int) {
        val untilMs = System.currentTimeMillis() + (minutes.coerceIn(1, 120) * 60_000L)
        scope.launch {
            repository.updateSettings { it.copy(familyPassUntilMs = untilMs) }
            onStatusBanner("Family Pass active for $minutes min — motion alerts paused while theft movement remains armed.")
        }
    }

    fun clearFamilyPass() {
        scope.launch {
            repository.updateSettings { it.copy(familyPassUntilMs = 0L) }
            onStatusBanner("Family Pass ended — full Sentry motion detection resumed.")
        }
    }

    fun addTrustedBleDevice(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) return
        scope.launch {
            repository.updateSettings { cur ->
                val list = cur.trustedBleAddressesCsv
                    .split(",", "\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()
                list.add(clean)
                cur.copy(trustedBleAddressesCsv = list.joinToString(","))
            }
            onStatusBanner("Added '$clean' to Trusted BLE proximity allowlist.")
        }
    }

    fun removeTrustedBleDevice(token: String) {
        scope.launch {
            repository.updateSettings { cur ->
                val list = cur.trustedBleAddressesCsv
                    .split(",", "\n")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals(token, ignoreCase = true) }
                cur.copy(trustedBleAddressesCsv = list.joinToString(","))
            }
        }
    }

    fun captureSentrySnapshotNow(trigger: SentryTriggerType = SentryTriggerType.MANUAL_CAPTURE) {
        val s = settingsProvider()
        val t = telemetryProvider()
        val (lat, lon) = sensorMonitor.fetchCurrentBestLocation()
        val transferClass = if (trigger == SentryTriggerType.MOTION_PHOTO) {
            OverBoltTransferClass.MOTION_PHOTO
        } else {
            OverBoltTransferClass.ROUTINE_SNAPSHOT
        }
        val severity = if (trigger == SentryTriggerType.MOTION_PHOTO) SentrySeverity.MOTION else SentrySeverity.INFO

        cameraEngine.captureSnapshot(trigger.name) { photoFile ->
            scope.launch {
                val decision = bandwidthController.evaluate(transferClass, s)
                val caption = "OverBolt Sentry [${trigger.name}] • Bolt 12V: ${String.format(Locale.US, "%.2f", t.aux12vVolts)}V • ${decision.recommendedBitrateLabel}"
                var status = SentryDeliveryStatus.QUEUED_WIFI
                var bytes = 0L
                var targetLabel = "Wi-Fi Outbox"

                if (decision.action != BandwidthAction.QUEUE_FOR_WIFI) {
                    val res = alertDispatcher.dispatchMediaAlert(s, caption, photoFile, isVideo = false)
                    bytes = res.bytesTransferred
                    targetLabel = res.targetLabel
                    status = if (res.ok) {
                        if (decision.action == BandwidthAction.SEND_NOW_WIFI) SentryDeliveryStatus.SENT_WIFI
                        else SentryDeliveryStatus.SENT_CELLULAR
                    } else {
                        SentryDeliveryStatus.FAILED_RETRY
                    }
                    if (decision.countsAgainstCellularCap && bytes > 0L) {
                        addCellularBytesUsed(bytes)
                    }
                }

                repository.saveSentryEvent(
                    SentryEventEntity(
                        timestampEpochMs = System.currentTimeMillis(),
                        triggerType = trigger,
                        severity = severity,
                        summaryText = if (photoFile != null) "$caption (${photoFile.name})" else "$caption (telemetry event)",
                        localMediaPath = photoFile?.absolutePath,
                        isVideoClip = false,
                        gpsLat = lat,
                        gpsLon = lon,
                        aux12vVolts = t.aux12vVolts,
                        speedMph = t.speedMph,
                        deliveryStatus = status,
                        bytesTransferred = bytes,
                        remoteTargetLabel = targetLabel
                    )
                )
                onStatusBanner("Sentry ${trigger.name}: ${status.name} ($targetLabel)")
            }
        }
    }

    fun triggerTheftEmergency(
        trigger: SentryTriggerType,
        detail: String,
        overrideLat: Double? = null,
        overrideLon: Double? = null
    ) {
        val s = settingsProvider()
        val t = telemetryProvider()
        val bestLoc = sensorMonitor.fetchCurrentBestLocation()
        val lat = overrideLat ?: bestLoc.first
        val lon = overrideLon ?: bestLoc.second

        // Immediately record 10s H.264 video clip (video-only for Sentry)
        cameraEngine.recordShortVideoClip(
            durationSeconds = 10,
            withAudio = false,
            isTrafficStop = false,
            saveToPreStopBuffer = false
        )

        scope.launch {
            // Engage ESP32-S3 Zero-Power Key Fob Hard Lockout so spare fob cannot be energized
            repository.updateSettings { it.copy(fobHardLockoutActive = true) }
            if (s.esp32BridgeBaseUrl.isNotBlank()) {
                externalApis.sendEsp32BridgeCommand(s.esp32BridgeBaseUrl, "/api/sentry-lockout", s.esp32AuthToken)
            }

            val mapsPin = if (lat != 0.0 || lon != 0.0) {
                String.format(Locale.US, "\nLocation: https://maps.google.com/?q=%.5f,%.5f", lat, lon)
            } else ""
            val msg = "🚨 OVERBOLT THEFT / MOVEMENT ALERT!\n$detail\nKey Fob Hard-Lockout: ENGAGED (0V)$mapsPin\nRecording 10s video clip over cellular..."
            val decision = bandwidthController.evaluate(OverBoltTransferClass.THEFT_EMERGENCY_CLIP, s)
            val res = alertDispatcher.dispatchTextAlert(s, msg)
            if (decision.countsAgainstCellularCap && res.bytesTransferred > 0L) {
                addCellularBytesUsed(res.bytesTransferred)
            }
            repository.saveSentryEvent(
                SentryEventEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    triggerType = trigger,
                    severity = SentrySeverity.THEFT_EMERGENCY,
                    summaryText = detail,
                    localMediaPath = null,
                    isVideoClip = true,
                    gpsLat = lat,
                    gpsLon = lon,
                    aux12vVolts = t.aux12vVolts,
                    speedMph = t.speedMph,
                    deliveryStatus = if (res.ok) SentryDeliveryStatus.SENT_CELLULAR else SentryDeliveryStatus.FAILED_RETRY,
                    bytesTransferred = res.bytesTransferred,
                    remoteTargetLabel = res.targetLabel
                )
            )
            onStatusBanner("THEFT ALERT SENT • Key Fob Hard-Lockout ENGAGED • Recording 10s clip!")
        }
    }

    private fun uploadSentryTheftVideoClip(file: File) {
        scope.launch {
            val s = settingsProvider()
            val caption = "🚨 OverBolt Sentry 10s Theft Movement Video Clip (${file.name})"
            val res = alertDispatcher.dispatchMediaAlert(s, caption, file, isVideo = true)
            if (res.bytesTransferred > 0L) {
                addCellularBytesUsed(res.bytesTransferred)
            }
            repository.saveSentryEvent(
                SentryEventEntity(
                    timestampEpochMs = System.currentTimeMillis(),
                    triggerType = SentryTriggerType.OBD_SPEED_MOVEMENT,
                    severity = SentrySeverity.THEFT_EMERGENCY,
                    summaryText = "10s Theft Video Clip (${SentryBandwidthController.formatBytes(file.length())})",
                    localMediaPath = file.absolutePath,
                    isVideoClip = true,
                    deliveryStatus = if (res.ok) SentryDeliveryStatus.SENT_CELLULAR else SentryDeliveryStatus.FAILED_RETRY,
                    bytesTransferred = res.bytesTransferred,
                    remoteTargetLabel = res.targetLabel
                )
            )
        }
    }

    fun clearFobHardLockout() {
        scope.launch {
            val s = settingsProvider()
            repository.updateSettings { it.copy(fobHardLockoutActive = false) }
            val espRes = externalApis.sendEsp32BridgeCommand(
                s.esp32BridgeBaseUrl,
                "/api/sentry-clear-lockout",
                s.esp32AuthToken
            )
            onStatusBanner("Key Fob Hard-Lockout cleared (${espRes.message}).")
        }
    }

    fun sendTestSentryAlert() {
        scope.launch {
            val s = settingsProvider()
            val res = alertDispatcher.dispatchTextAlert(
                s,
                "[OverBolt OS] Sentry Mode alert test OK • Network: ${bandwidthController.inspectNetwork().transportLabel}"
            )
            onStatusBanner(res.message)
        }
    }

    fun flushWifiOutboxNow() {
        scope.launch {
            val s = settingsProvider()
            val net = bandwidthController.inspectNetwork()
            val pending = repository.getPendingOutboxSentryEvents()
            if (pending.isEmpty()) {
                onStatusBanner("Wi-Fi Outbox is empty — all Sentry events are synced!")
                return@launch
            }
            var sent = 0
            for (ev in pending) {
                val file = ev.localMediaPath?.let { File(it) }?.takeIf { it.exists() }
                val res = alertDispatcher.dispatchMediaAlert(s, ev.summaryText, file, ev.isVideoClip)
                if (res.ok) {
                    sent++
                    repository.updateSentryEvent(
                        ev.copy(
                            deliveryStatus = if (net.isUnmeteredWifi) SentryDeliveryStatus.SENT_WIFI else SentryDeliveryStatus.SENT_CELLULAR,
                            bytesTransferred = res.bytesTransferred,
                            remoteTargetLabel = res.targetLabel
                        )
                    )
                    if (!net.isUnmeteredWifi && res.bytesTransferred > 0L) {
                        addCellularBytesUsed(res.bytesTransferred)
                    }
                }
            }
            onStatusBanner("Flushed $sent of ${pending.size} queued Sentry event(s).")
        }
    }

    private fun handleCameraMotionEvent(motionScore: Int) {
        val s = settingsProvider()
        if (!s.sentryArmed) return
        if (SentrySensorAndGuardMonitor.isFamilyPassActive(s)) return
        if (SentrySensorAndGuardMonitor.isTrustedBleNearby(discoveredBleProvider(), s)) return
        val guard = sensorMonitor.readPhoneBatteryAndThermal(telemetryProvider().aux12vVolts, s.wirelessChargingThermalGuard)
        if (guard.safetyPauseReason != null) return
        captureSentrySnapshotNow(SentryTriggerType.MOTION_PHOTO)
    }

    private fun startPeriodicSnapshotLoop() {
        periodicSnapshotJob?.cancel()
        periodicSnapshotJob = scope.launch {
            while (isActive) {
                val intervalMin = settingsProvider().periodicIntervalMinutes.coerceIn(5, 180)
                delay(intervalMin * 60_000L)
                val cur = settingsProvider()
                if (cur.sentryArmed) {
                    val guard = sensorMonitor.readPhoneBatteryAndThermal(telemetryProvider().aux12vVolts, cur.wirelessChargingThermalGuard)
                    if (guard.safetyPauseReason == null) {
                        captureSentrySnapshotNow(SentryTriggerType.PERIODIC_SNAPSHOT)
                    }
                }
            }
        }
    }

    // =====================================================================================
    // PASSENGER CARE & GUEST AUDIO MODE
    // =====================================================================================
    fun openPassengerCareDash() {
        careAudioController.refreshAudioState()
        careAudioController.setStage(PassengerCareStage.WELCOME_PROMPT)
        _careDashOverlayVisible.value = true
    }

    fun closePassengerCareDash() {
        careAudioController.stopSparePhoneGuestDjServer()
        _careDashOverlayVisible.value = false
        scope.launch {
            repository.updateSettings { it.copy(careGuestModeActive = false) }
        }
    }

    fun activateGuestAudioFlow() {
        val s = settingsProvider()
        scope.launch {
            repository.updateSettings { it.copy(careGuestModeActive = true) }
        }
        if (s.careAudioMode == "SPARE_PHONE_GUEST") {
            careAudioController.startSparePhoneGuestDjServer()
        }
        careAudioController.setStage(PassengerCareStage.CONNECT_GUIDE)
    }

    fun driverReturnedReclaimAudio() {
        val s = settingsProvider()
        careAudioController.stopSparePhoneGuestDjServer()
        scope.launch {
            repository.updateSettings { it.copy(careGuestModeActive = false) }
        }
        if (s.careAudioMode == "SPARE_PHONE_GUEST") {
            careAudioController.setStage(PassengerCareStage.WELCOME_PROMPT)
            onStatusBanner("Spare-Phone Guest Mode turned OFF — zero Bluetooth connections for guests to remove!")
        } else {
            careAudioController.setStage(PassengerCareStage.DRIVER_RETURN_DISCONNECT)
            onStatusBanner("Showing quick Bluetooth disconnect guide for passenger.")
        }
    }

    // =====================================================================================
    // POLICE TRAFFIC STOP MODE + AUTOMATED SOCIAL POSTING + PRACTICE TEST DRILL
    // =====================================================================================
    fun activateTrafficStopMode(isTestMode: Boolean) {
        val s = settingsProvider()
        val (lat, lon) = sensorMonitor.fetchCurrentBestLocation()
        val publicUrl = s.trafficStopPublicViewerUrl.trim()

        _trafficStopOverlayVisible.value = true
        _trafficStopElapsedSeconds.value = 0L
        _trafficStopSegmentsUploaded.value = 0
        _trafficStopPreStopUploaded.value = 0
        _trafficStopIiweyQueued.value = 0
        _trafficStopSocialResults.value = emptyList()

        trafficStopTimerJob?.cancel()
        trafficStopTimerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                _trafficStopElapsedSeconds.value = _trafficStopElapsedSeconds.value + 1L
            }
        }

        // Start continuous 15-second video+audio capture loop
        cameraEngine.startTrafficStopContinuousLoop()

        scope.launch {
            repository.updateSettings {
                it.copy(trafficStopActive = true, trafficStopIsTestMode = isTestMode)
            }

            // 1. Create persistent Room session archive
            val sessionId = repository.saveTrafficStopSession(
                TrafficStopSessionEntity(
                    isTestMode = isTestMode,
                    startedAtMs = System.currentTimeMillis(),
                    gpsLat = lat,
                    gpsLon = lon,
                    publicViewerUrl = publicUrl,
                    streamTargetsSummary = buildStreamTargetSummary(s),
                    notes = if (isTestMode) "Practice Test Drill" else "Active Police Traffic Stop"
                )
            )
            activeTrafficStopSessionId = sessionId

            // 2. Probe configured RTMPS live stream targets in parallel
            launch { cameraEngine.probeRtmpsTarget(s.trafficStopRtmpsPrimaryUrl, isPrimary = true) }
            launch { cameraEngine.probeRtmpsTarget(s.trafficStopRtmpsBackupUrl, isPrimary = false) }

            // 3. Send Telegram / Discord alert with location & public livestream link
            val alertText = socialDispatcher.buildBroadcastCopy(publicUrl, lat, lon, isTestMode)
            if (!isTestMode || s.trafficStopTestSendLiveAlerts) {
                val alertRes = alertDispatcher.dispatchTextAlert(s, alertText)
                if (alertRes.bytesTransferred > 0L) addCellularBytesUsed(alertRes.bytesTransferred)
            }

            // 4. Automated multi-platform social media fan-out (Bluesky, Threads, FB Page, X, Reddit, IG, Webhook)
            val socialResults = socialDispatcher.broadcastAllEnabled(
                settings = s,
                publicViewerUrl = publicUrl,
                lat = lat,
                lon = lon,
                isTestMode = isTestMode
            )
            _trafficStopSocialResults.value = socialResults

            // 5. Upload any buffered rolling 5-minute pre-stop local video segments
            val preStopFiles = cameraEngine.getPreStopBufferFiles()
            var preUploaded = 0
            for (f in preStopFiles) {
                if (!isTestMode || s.trafficStopTestSendLiveAlerts) {
                    val caption = if (isTestMode) "[OverBolt OS Test] Pre-stop buffer test clip (${f.name})"
                    else "PRE-STOP 5-MIN BUFFER ARCHIVE (${f.name})"
                    val r = alertDispatcher.dispatchMediaAlert(s, caption, f, isVideo = true)
                    if (r.ok) preUploaded++
                    if (r.bytesTransferred > 0L) addCellularBytesUsed(r.bytesTransferred)
                } else {
                    preUploaded++
                }
            }
            _trafficStopPreStopUploaded.value = preUploaded

            // 6. Queue all 4 IIWEY N5 camera channels (Front 2K, Rear 1080p, Left Cabin, Right Cabin)
            launch(Dispatchers.IO) {
                val iiweyStatus = dashCamClient.probeAndListClips(s.iiweyDashCamBaseUrl)
                val count = if (iiweyStatus.reachable) iiweyStatus.discoveredFiles.size.coerceAtLeast(4) else 4
                _trafficStopIiweyQueued.value = count
                updateActiveTrafficStopSessionInDb()
            }

            updateActiveTrafficStopSessionInDb()
            onStatusBanner(
                if (isTestMode) "TEST DRILL ACTIVE — Benign drill alerts & dashboard verification running."
                else "TRAFFIC STOP MODE ACTIVE — Live streaming, recording & cross-posting!"
            )
        }
    }

    fun stopTrafficStopMode(verifiedByPrimaryPhone: Boolean) {
        val s = settingsProvider()
        val wasTest = s.trafficStopIsTestMode
        trafficStopTimerJob?.cancel()
        cameraEngine.stopTrafficStopContinuousLoop()
        _trafficStopOverlayVisible.value = false

        scope.launch {
            repository.updateSettings {
                it.copy(trafficStopActive = false, trafficStopIsTestMode = false)
            }
            // Also notify in-car spare phone over authenticated token so it stops streaming cleanly
            if (s.sparePhoneSyncBaseUrl.isNotBlank()) {
                alertDispatcher.sendSparePhoneCommand(
                    baseUrl = s.sparePhoneSyncBaseUrl,
                    endpointPath = "/api/spare/stop-traffic-stop",
                    authToken = s.esp32AuthToken,
                    jsonBody = JSONObject().put("verifiedPrimaryPhone", verifiedByPrimaryPhone)
                )
            }
            if (!wasTest || s.trafficStopTestSendLiveAlerts) {
                val endText = if (wasTest) {
                    "[OverBolt OS Test] Practice drill ended cleanly after ${_trafficStopElapsedSeconds.value}s."
                } else {
                    "OverBolt OS: Traffic Stop Mode stopped by verified Primary Phone after ${_trafficStopElapsedSeconds.value}s (${_trafficStopSegmentsUploaded.value} cloud segments archived)."
                }
                alertDispatcher.dispatchTextAlert(s, endText)
            }
            updateActiveTrafficStopSessionInDb(
                stoppedAtMs = System.currentTimeMillis(),
                verifiedStop = verifiedByPrimaryPhone
            )
            activeTrafficStopSessionId = null
            onStatusBanner(
                if (wasTest) "Traffic Stop Test Drill stopped."
                else "Traffic Stop Mode stopped by verified Primary Phone."
            )
        }
    }

    private fun uploadTrafficStopVideoSegment(file: File) {
        scope.launch {
            val s = settingsProvider()
            val isTest = s.trafficStopIsTestMode
            val segNum = _trafficStopSegmentsUploaded.value + 1
            if (!isTest || s.trafficStopTestSendLiveAlerts) {
                val caption = if (isTest) "[OverBolt OS Test] Rolling 15s drill segment #$segNum"
                else "🔴 TRAFFIC STOP LIVE SEGMENT #$segNum (Video + Audio)"
                val res = alertDispatcher.dispatchMediaAlert(s, caption, file, isVideo = true)
                if (res.bytesTransferred > 0L) addCellularBytesUsed(res.bytesTransferred)
            }
            _trafficStopSegmentsUploaded.value = segNum
            updateActiveTrafficStopSessionInDb()
        }
    }

    private suspend fun updateActiveTrafficStopSessionInDb(
        stoppedAtMs: Long? = null,
        verifiedStop: Boolean = false
    ) {
        val id = activeTrafficStopSessionId ?: return
        val s = settingsProvider()
        val (lat, lon) = sensorMonitor.fetchCurrentBestLocation()
        repository.updateTrafficStopSession(
            TrafficStopSessionEntity(
                id = id,
                isTestMode = s.trafficStopIsTestMode,
                startedAtMs = System.currentTimeMillis() - (_trafficStopElapsedSeconds.value * 1000L),
                stoppedAtMs = stoppedAtMs,
                gpsLat = lat,
                gpsLon = lon,
                publicViewerUrl = s.trafficStopPublicViewerUrl,
                streamTargetsSummary = buildStreamTargetSummary(s),
                socialPostResultsJson = SocialBroadcastDispatcher.serializeResults(_trafficStopSocialResults.value),
                uploadedSegmentsCount = _trafficStopSegmentsUploaded.value,
                preStopBufferSegmentsUploaded = _trafficStopPreStopUploaded.value,
                iiweyClipsQueuedCount = _trafficStopIiweyQueued.value,
                stoppedByPrimaryPhoneVerified = verifiedStop,
                notes = if (s.trafficStopIsTestMode) "Practice Test Drill" else "Police Traffic Stop"
            )
        )
    }

    private fun buildStreamTargetSummary(s: OverBoltSettings): String {
        val targets = mutableListOf<String>()
        if (s.trafficStopRtmpsPrimaryUrl.isNotBlank()) targets += "Primary RTMPS"
        if (s.trafficStopRtmpsBackupUrl.isNotBlank()) targets += "Backup RTMPS"
        if (s.telegramBotToken.isNotBlank()) targets += "Telegram Cloud"
        if (s.discordWebhookUrl.isNotBlank()) targets += "Discord Cloud"
        return if (targets.isEmpty()) "Local + IIWEY 4-Ch" else targets.joinToString(" + ")
    }

    private suspend fun addCellularBytesUsed(bytes: Long) {
        if (bytes <= 0L) return
        repository.updateSettings { cur ->
            cur.copy(monthlyCellularBytesUsed = cur.monthlyCellularBytesUsed + bytes)
        }
    }

    fun release() {
        armCountdownJob?.cancel()
        periodicSnapshotJob?.cancel()
        trafficStopTimerJob?.cancel()
        sensorMonitor.stopMonitoring()
        careAudioController.stopSparePhoneGuestDjServer()
        cameraEngine.release()
    }
}
