package com.example.overbolt.domain

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.overbolt.data.local.RoutePointEntity
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripSourceType
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.obd.BoltLiveTelemetry
import com.example.overbolt.obd.ObdConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Semantic role of a user-saved local geofence anchor.
 * 100% PII-free: defaults to empty JSON `[]` in DataStore until the driver pins their own tags.
 */
enum class GeofenceTagRole(val displayTitle: String) {
    WORK("Work / Shift Site"),
    OVERNIGHT_HOME("Overnight Residence"),
    CHARGER("EV Charger Site"),
    CUSTOM("Custom Client / Stop")
}

/**
 * Local-only geofence anchor stored inside DataStore `savedGeofenceTagsJson`.
 */
data class SavedGeofenceTag(
    val id: String,
    val label: String,
    val role: GeofenceTagRole,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int = 85
)

/**
 * Current operating state of OverBolt OS's low-power background trip & geofence monitor.
 */
enum class AutoTripDaemonPhase {
    DISABLED,
    LOW_POWER_STANDBY,
    ACTIVE_RECORDING,
    GRACE_DEBOUNCE
}

/**
 * Completed automatic trip payload emitted after the driver parks / disconnects Bluetooth
 * and the configured `gracePeriodMinutes` debounce window elapses without resuming driving.
 */
data class CompletedAutoTripPayload(
    val startEpochMs: Long,
    val endEpochMs: Long,
    val milesDriven: Double,
    val netKwhConsumed: Double,
    val regenKwhCaptured: Double,
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val startLabel: String,
    val endLabel: String,
    val startOdo: Double?,
    val endOdo: Double?,
    val classification: TripClassification,
    val businessPurpose: String,
    val sourceType: TripSourceType,
    val routePoints: List<RoutePointEntity>
)

/**
 * Reactive snapshot rendered on the Trips screen so the driver can verify low-power standby,
 * active Bluetooth car pairing, current geofence anchor, and active auto-trip mileage.
 */
data class AutoTripLiveState(
    val phase: AutoTripDaemonPhase = AutoTripDaemonPhase.LOW_POWER_STANDBY,
    val triggerReason: String = "Standby (listening for Car Bluetooth, OBD movement, or Geofence departure)",
    val connectedCarBluetoothName: String? = null,
    val currentGeofenceTag: SavedGeofenceTag? = null,
    val departureGeofenceTag: SavedGeofenceTag? = null,
    val activeTripStartEpochMs: Long = 0L,
    val graceRemainingSeconds: Int = 0,
    val accumulatedGpsMiles: Double = 0.0,
    val breadcrumbCount: Int = 0,
    val lastKnownLat: Double? = null,
    val lastKnownLng: Double? = null,
    val hasLocationPermission: Boolean = false,
    val hasBluetoothPermission: Boolean = false
)

/**
 * =========================================================================================
 * OVERBOLT OS — LOW-POWER BACKGROUND GEOFENCE & BLUETOOTH AUTO-TRIP COORDINATOR
 * =========================================================================================
 *
 * Engineered to consume near-zero battery while parked:
 * 1. **Standby Mode (`LOW_POWER_STANDBY`):**
 *    - Zero active GPS polling and zero CAN-bus wakeups (respects the 12.85V Parked Sleep Guard).
 *    - Listens passively to Android OS `BluetoothDevice.ACTION_ACL_CONNECTED` / `ACTION_ACL_DISCONNECTED`
 *      events for the car head-unit (`MyLink`, `Bolt`, `AAWireless`) or `Android-Vlink`/`IOS-Vlink`,
 *      plus `LocationManager.PASSIVE_PROVIDER` and coarse 60s / 75m `NETWORK_PROVIDER` cell/Wi-Fi fixes.
 * 2. **Active Drive Mode (`ACTIVE_RECORDING`):**
 *    - Triggered automatically when:
 *      (a) Car/Vgate Bluetooth connects and vehicle moves (`> 5 mph` or leaves current geofence),
 *      (b) OBD2 CAN reports `speedMph > 5.0` and `gear != P`, or
 *      (c) Passive/network location detects sustained departure (`> 6.5 m/s` / ~14.5 mph) from a
 *          saved `SavedGeofenceTag`.
 *    - Promotes to `GPS_PROVIDER` (`5s` / `15m` min distance) ONLY while driving to record exact
 *      `RoutePointEntity` breadcrumbs and Haversine fallback miles.
 * 3. **Grace-Period Debounce (`GRACE_DEBOUNCE`):**
 *    - When Bluetooth disconnects or the car shifts into Park (`0 mph`), starts a non-blocking
 *      `gracePeriodMinutes` countdown so brief gas/coffee/errand stops merge seamlessly if driving
 *      resumes within the grace window.
 * 4. **Geofence Arrival Automations:**
 *    - Entering/parking inside a `WORK` geofence automatically arms `T0` on `OverBoltWatchBridgeServer`
 *      (and stamps `T1` when `isChargerPluggedIn` turns true inside the `WORK` geofence).
 *    - Parking inside an `OVERNIGHT_HOME` geofence during evening/overnight hours (`20:00..05:59`)
 *      optionally stamps today's local SHA-256 `CustodyDayRecordEntity` residence tag.
 */
class AutoTripAndGeofenceCoordinator(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settingsProvider: () -> OverBoltSettings,
    private val telemetryProvider: () -> BoltLiveTelemetry,
    private val defaultJobClassificationProvider: () -> Pair<TripClassification, String>,
    private val onRequestAutoVgateScan: () -> Unit,
    private val onWorkGeofenceArrived: (String) -> Unit,
    private val onWorkChargerPluggedIn: () -> Unit,
    private val onOvernightResidenceConfirmed: (dateIso: String, residenceLabel: String) -> Unit,
    private val onAutoTripCompleted: (CompletedAutoTripPayload) -> Unit,
    private val onResetObdTripAccumulators: () -> Unit,
    private val onStatusMessage: (String) -> Unit
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _state = MutableStateFlow(AutoTripLiveState())
    val state: StateFlow<AutoTripLiveState> = _state.asStateFlow()

    private var receiverRegistered = false
    private var passiveListenersRegistered = false
    private var activeGpsRegistered = false

    private var graceCountdownJob: Job? = null
    private val activeRoutePoints = mutableListOf<RoutePointEntity>()
    private var startLat: Double? = null
    private var startLng: Double? = null
    private var lastBreadcrumbLat: Double? = null
    private var lastBreadcrumbLng: Double? = null
    private var startOdoSnapshot: Double? = null
    private var peakObservedObdMiles: Double = 0.0
    private var peakObservedNetKwh: Double = 0.0
    private var peakObservedRegenKwh: Double = 0.0
    private var usedLiveObdDuringTrip: Boolean = false
    private var lastArmedWorkTagId: String? = null
    private var lastStampedWorkPlugDate: String? = null
    private var lastStampedOvernightDate: String? = null

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val s = settingsProvider()
            if (!s.autoBackgroundTripEnabled) return
            val action = intent?.action ?: return
            val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
            val mac = runCatching { device?.address.orEmpty() }.getOrDefault("")
            val devName = if (hasBluetoothConnectPermission(context)) {
                runCatching { device?.name.orEmpty() }.getOrDefault("")
            } else {
                ""
            }

            if (!matchesCarOrVgateBluetooth(devName, mac, s)) return
            val displayBt = devName.ifBlank { mac.ifBlank { "Vehicle Bluetooth" } }

            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    OverBoltDebugLogger.log("AUTO-TRIP", "BT_CONNECTED", "Matched vehicle BT: $displayBt")
                    _state.update { it.copy(connectedCarBluetoothName = displayBt) }
                    if (s.autoConnectVgateOnCarBt) {
                        onRequestAutoVgateScan()
                    }
                    // Prime GPS & auto-trip recording on car Bluetooth link
                    beginOrResumeAutoTrip(reason = "Car Bluetooth connected ($displayBt)")
                }

                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    OverBoltDebugLogger.log("AUTO-TRIP", "BT_DISCONNECTED", "Vehicle BT disconnected: $displayBt")
                    _state.update { it.copy(connectedCarBluetoothName = null) }
                    if (_state.value.phase == AutoTripDaemonPhase.ACTIVE_RECORDING) {
                        enterGracePeriodDebounce("Bluetooth disconnected ($displayBt)")
                    }
                }
            }
        }
    }

    private val standbyLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleIncomingLocationFix(location, isHighFreqGps = false)
        }
        @Deprecated("Deprecated in Android API")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    private val activeGpsLocationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            handleIncomingLocationFix(location, isHighFreqGps = true)
        }
        @Deprecated("Deprecated in Android API")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    /**
     * Synchronizes background BroadcastReceiver and low-power LocationManager registration
     * whenever user preferences or runtime permissions change.
     */
    fun syncWithSettings(settings: OverBoltSettings) {
        val hasLoc = hasAnyLocationPermission(context)
        val hasBt = hasBluetoothConnectPermission(context)
        _state.update {
            it.copy(
                hasLocationPermission = hasLoc,
                hasBluetoothPermission = hasBt
            )
        }

        if (!settings.autoBackgroundTripEnabled) {
            graceCountdownJob?.cancel()
            graceCountdownJob = null
            unregisterActiveGps()
            unregisterStandbyListeners()
            unregisterBluetoothReceiver()
            _state.update {
                it.copy(
                    phase = AutoTripDaemonPhase.DISABLED,
                    triggerReason = "Background auto-trip logging paused by user",
                    graceRemainingSeconds = 0
                )
            }
            return
        }

        registerBluetoothReceiverIfNeeded()
        detectAlreadyConnectedCarAudioDevice(settings)
        if (hasLoc) {
            registerStandbyListenersIfNeeded()
            seedInitialLastKnownLocation(settings)
        } else {
            unregisterStandbyListeners()
            unregisterActiveGps()
        }

        if (_state.value.phase == AutoTripDaemonPhase.DISABLED) {
            _state.update {
                it.copy(
                    phase = AutoTripDaemonPhase.LOW_POWER_STANDBY,
                    triggerReason = "Low-power standby (passive geofence + Bluetooth watch)"
                )
            }
        }
    }

    /**
     * Detects if the phone is ALREADY routed to Chevrolet MyLink / AAWireless / vehicle Bluetooth
     * audio when OverBolt OS starts (since `ACTION_ACL_CONNECTED` is edge-triggered and won't
     * re-fire for an already-established link). Uses `AudioManager.getDevices` (API 23+, zero
     * runtime permissions required).
     */
    private fun detectAlreadyConnectedCarAudioDevice(settings: OverBoltSettings) {
        if (_state.value.connectedCarBluetoothName != null) return
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return
        val btTypes = buildSet {
            add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(AudioDeviceInfo.TYPE_BLE_HEADSET)
                add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
            }
        }
        val matchedProductName = outputs
            .filter { it.type in btTypes }
            .map { it.productName?.toString()?.trim().orEmpty() }
            .firstOrNull { name ->
                name.isNotEmpty() && matchesCarOrVgateBluetooth(name, null, settings)
            }

        if (matchedProductName != null) {
            OverBoltDebugLogger.log(
                "AUTO-TRIP",
                "BT_PRECONNECTED",
                "Detected active vehicle Bluetooth audio route at startup: $matchedProductName"
            )
            _state.update { it.copy(connectedCarBluetoothName = matchedProductName) }
            if (settings.autoConnectVgateOnCarBt) {
                onRequestAutoVgateScan()
            }
        }
    }

    /**
     * Called on every `BoltLiveTelemetry` emission from `BoltObdBleClient`.
     * Starts/resumes auto-trips on real driving (`> 5 mph`), tracks peak OBD mileage & kWh,
     * enters grace-period debounce on Park (`P` + `< 0.5 mph`), and anchors `T1` workplace
     * ChargePoint plug-ins automatically.
     */
    fun onObdTelemetryUpdated(t: BoltLiveTelemetry) {
        val s = settingsProvider()
        if (!s.autoBackgroundTripEnabled) return
        // Do not auto-persist synthetic bench simulation trips into the user's real IRS ledger unless forced
        if (t.connectionState == ObdConnectionState.BENCH_SAFETY_SIMULATION) return

        val tags = parseGeofenceTags(s.savedGeofenceTagsJson)
        val curLat = _state.value.lastKnownLat
        val curLng = _state.value.lastKnownLng
        val matchedTag = if (curLat != null && curLng != null) {
            findMatchingGeofence(curLat, curLng, tags)
        } else {
            null
        }

        // Workplace L2 plug-in (`T1`) hardware timestamp anchor
        if (t.isChargerPluggedIn && matchedTag?.role == GeofenceTagRole.WORK) {
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            if (lastStampedWorkPlugDate != today) {
                lastStampedWorkPlugDate = today
                onWorkChargerPluggedIn()
            }
        }

        val isMovingOnCan = t.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN &&
            t.speedMph > 5.0 && !t.gearPosition.equals("P", ignoreCase = true)

        if (isMovingOnCan) {
            usedLiveObdDuringTrip = true
            if (_state.value.phase != AutoTripDaemonPhase.ACTIVE_RECORDING) {
                beginOrResumeAutoTrip("Bolt CAN movement (${String.format(Locale.US, "%.0f", t.speedMph)} mph)")
            }
        }

        if (_state.value.phase == AutoTripDaemonPhase.ACTIVE_RECORDING ||
            _state.value.phase == AutoTripDaemonPhase.GRACE_DEBOUNCE
        ) {
            if (t.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN) {
                usedLiveObdDuringTrip = true
                if (startOdoSnapshot == null && t.odometerMiles > 0.0) {
                    startOdoSnapshot = if (t.activeTripStartOdometer > 0.0) t.activeTripStartOdometer else t.odometerMiles
                }
                peakObservedObdMiles = max(peakObservedObdMiles, t.activeTripMiles)
                peakObservedNetKwh = max(peakObservedNetKwh, t.activeTripNetKwh)
                peakObservedRegenKwh = max(peakObservedRegenKwh, t.activeTripRegenKwh)
            }

            val parkedOnCan = t.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN &&
                t.gearPosition.equals("P", ignoreCase = true) && t.speedMph < 0.5 &&
                (peakObservedObdMiles >= MIN_AUTO_TRIP_MILES || _state.value.accumulatedGpsMiles >= MIN_AUTO_TRIP_MILES)

            if (parkedOnCan && _state.value.phase == AutoTripDaemonPhase.ACTIVE_RECORDING) {
                enterGracePeriodDebounce("Shifted into Park (P)")
            }
        }
    }

    /**
     * Allows the driver to manually start or finish an active background auto-trip immediately.
     */
    fun startManualAutoTripCapture() {
        beginOrResumeAutoTrip("Manual background capture started")
    }

    fun finishActiveAutoTripNow() {
        if (_state.value.phase == AutoTripDaemonPhase.ACTIVE_RECORDING ||
            _state.value.phase == AutoTripDaemonPhase.GRACE_DEBOUNCE
        ) {
            graceCountdownJob?.cancel()
            graceCountdownJob = null
            finalizeActiveAutoTrip(forceSaveEvenIfShort = true)
        }
    }

    /**
     * Queries the best available device location (or uses provided coordinates) so the driver can
     * pin a new local Geofence Tag (`WORK`, `OVERNIGHT_HOME`, `CHARGER`, `CUSTOM`) in 1 tap.
     */
    @SuppressLint("MissingPermission")
    fun resolveCurrentCoordinates(): Pair<Double, Double>? {
        val cachedLat = _state.value.lastKnownLat
        val cachedLng = _state.value.lastKnownLng
        if (cachedLat != null && cachedLng != null && isValidCoordinate(cachedLat, cachedLng)) {
            return cachedLat to cachedLng
        }
        if (!hasAnyLocationPermission(context)) return null
        val lm = locationManager ?: return null
        val candidates = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
        }.filter { loc ->
            isValidCoordinate(loc.latitude, loc.longitude)
        }
        // Select the freshest cached fix across all providers so an old stale GPS fix never beats a fresh Network fix
        val best = candidates.maxByOrNull { it.time } ?: return null
        _state.update { it.copy(lastKnownLat = best.latitude, lastKnownLng = best.longitude) }
        return best.latitude to best.longitude
    }

    private fun handleIncomingLocationFix(location: Location, isHighFreqGps: Boolean) {
        val s = settingsProvider()
        if (!s.autoBackgroundTripEnabled) return
        val lat = location.latitude
        val lng = location.longitude
        if (!isValidCoordinate(lat, lng)) return

        val tags = parseGeofenceTags(s.savedGeofenceTagsJson)
        val matchedTag = findMatchingGeofence(lat, lng, tags)
        val prevTag = _state.value.currentGeofenceTag

        _state.update {
            it.copy(
                lastKnownLat = lat,
                lastKnownLng = lng,
                currentGeofenceTag = matchedTag
            )
        }

        // Geofence arrival checks when vehicle is slow / parked (< 3.0 m/s ~ 6.7 mph)
        val speedMps = if (location.hasSpeed()) location.speed else 0f
        if (matchedTag != null && speedMps < 3.0f) {
            handleGeofenceArrivalAutomations(matchedTag, s)
        } else if (matchedTag == null) {
            lastArmedWorkTagId = null
        }

        // Auto-start if leaving a saved geofence or moving at sustained road speed (> 6.5 m/s ~ 14.5 mph)
        val departedSavedTag = prevTag != null && matchedTag == null && speedMps >= 3.5f
        if (_state.value.phase == AutoTripDaemonPhase.LOW_POWER_STANDBY &&
            (departedSavedTag || speedMps >= 6.5f)
        ) {
            beginOrResumeAutoTrip(
                reason = if (departedSavedTag) {
                    "Departed geofence '${prevTag?.label}'"
                } else {
                    "Sustained vehicle motion detected"
                },
                initialDepartureTag = prevTag
            )
        } else if (_state.value.phase == AutoTripDaemonPhase.GRACE_DEBOUNCE && speedMps >= 5.0f) {
            beginOrResumeAutoTrip("Driving resumed within grace period")
        }

        // Accumulate GPS distance & breadcrumbs during an active trip
        if (_state.value.phase == AutoTripDaemonPhase.ACTIVE_RECORDING) {
            if (startLat == null || startLng == null) {
                startLat = lat
                startLng = lng
            }
            val prevLat = lastBreadcrumbLat
            val prevLng = lastBreadcrumbLng
            if (prevLat == null || prevLng == null) {
                lastBreadcrumbLat = lat
                lastBreadcrumbLng = lng
                appendRoutePoint(location)
            } else {
                val deltaMeters = haversineMeters(prevLat, prevLng, lat, lng)
                // Ignore GPS multipath jitter (< 12m) and impossible teleports (> 2,500m in a single hop)
                if (deltaMeters in 12.0..2500.0) {
                    val deltaMiles = deltaMeters / METERS_PER_MILE
                    lastBreadcrumbLat = lat
                    lastBreadcrumbLng = lng
                    appendRoutePoint(location)
                    _state.update {
                        it.copy(
                            accumulatedGpsMiles = it.accumulatedGpsMiles + deltaMiles,
                            breadcrumbCount = activeRoutePoints.size
                        )
                    }
                }
            }
        }
    }

    private fun appendRoutePoint(location: Location) {
        if (activeRoutePoints.size >= MAX_ROUTE_POINTS_PER_TRIP) return
        val t = telemetryProvider()
        activeRoutePoints.add(
            RoutePointEntity(
                tripId = 0L,
                timestampEpochMs = if (location.time > 0L) location.time else System.currentTimeMillis(),
                latitude = location.latitude,
                longitude = location.longitude,
                elevationMeters = if (location.hasAltitude()) location.altitude else 0.0,
                speedMps = if (location.hasSpeed()) location.speed else (t.speedMph / 2.23694).toFloat(),
                instantPowerKw = t.instantPowerKw,
                hydraulicBrakeKpa = t.hydraulicBrakeKpa,
                longitudinalGForce = t.longitudinalGForce
            )
        )
    }

    private fun handleGeofenceArrivalAutomations(tag: SavedGeofenceTag, settings: OverBoltSettings) {
        when (tag.role) {
            GeofenceTagRole.WORK -> {
                if (lastArmedWorkTagId != tag.id) {
                    lastArmedWorkTagId = tag.id
                    onWorkGeofenceArrived(tag.label)
                }
                if (telemetryProvider().isChargerPluggedIn) {
                    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    if (lastStampedWorkPlugDate != today) {
                        lastStampedWorkPlugDate = today
                        onWorkChargerPluggedIn()
                    }
                }
            }

            GeofenceTagRole.OVERNIGHT_HOME -> {
                if (settings.autoStampOvernightGeofence) {
                    val cal = Calendar.getInstance()
                    val hour = cal.get(Calendar.HOUR_OF_DAY)
                    // Evening / overnight window: 20:00 through 05:59 local time
                    if (hour >= 20 || hour < 6) {
                        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
                        if (lastStampedOvernightDate != todayIso) {
                            lastStampedOvernightDate = todayIso
                            onOvernightResidenceConfirmed(todayIso, tag.label)
                        }
                    }
                }
            }

            GeofenceTagRole.CHARGER, GeofenceTagRole.CUSTOM -> Unit
        }
    }

    private fun beginOrResumeAutoTrip(
        reason: String,
        initialDepartureTag: SavedGeofenceTag? = null
    ) {
        val currentPhase = _state.value.phase
        graceCountdownJob?.cancel()
        graceCountdownJob = null

        if (currentPhase == AutoTripDaemonPhase.GRACE_DEBOUNCE) {
            OverBoltDebugLogger.log("AUTO-TRIP", "RESUME_GRACE", reason)
            registerActiveGpsIfPermitted()
            _state.update {
                it.copy(
                    phase = AutoTripDaemonPhase.ACTIVE_RECORDING,
                    triggerReason = reason,
                    graceRemainingSeconds = 0
                )
            }
            return
        }

        if (currentPhase == AutoTripDaemonPhase.ACTIVE_RECORDING) return

        // Starting a brand-new auto-recorded trip
        val nowMs = System.currentTimeMillis()
        val s = settingsProvider()
        val tags = parseGeofenceTags(s.savedGeofenceTagsJson)
        val curLat = _state.value.lastKnownLat
        val curLng = _state.value.lastKnownLng
        val depTag = initialDepartureTag ?: if (curLat != null && curLng != null) {
            findMatchingGeofence(curLat, curLng, tags)
        } else {
            null
        }

        activeRoutePoints.clear()
        startLat = curLat
        startLng = curLng
        lastBreadcrumbLat = curLat
        lastBreadcrumbLng = curLng
        val t = telemetryProvider()
        startOdoSnapshot = t.odometerMiles.takeIf { it > 0.0 }
        peakObservedObdMiles = 0.0
        peakObservedNetKwh = 0.0
        peakObservedRegenKwh = 0.0
        usedLiveObdDuringTrip = t.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN

        if (curLat != null && curLng != null) {
            activeRoutePoints.add(
                RoutePointEntity(
                    tripId = 0L,
                    timestampEpochMs = nowMs,
                    latitude = curLat,
                    longitude = curLng,
                    speedMps = (t.speedMph / 2.23694).toFloat(),
                    instantPowerKw = t.instantPowerKw
                )
            )
        }

        registerActiveGpsIfPermitted()
        OverBoltDebugLogger.log("AUTO-TRIP", "TRIP_START", "$reason (startTag=${depTag?.label ?: "untagged"})")
        _state.update {
            it.copy(
                phase = AutoTripDaemonPhase.ACTIVE_RECORDING,
                triggerReason = reason,
                departureGeofenceTag = depTag,
                activeTripStartEpochMs = nowMs,
                graceRemainingSeconds = 0,
                accumulatedGpsMiles = 0.0,
                breadcrumbCount = activeRoutePoints.size
            )
        }
    }

    private fun enterGracePeriodDebounce(reason: String) {
        if (_state.value.phase != AutoTripDaemonPhase.ACTIVE_RECORDING) return
        val graceMinutes = settingsProvider().gracePeriodMinutes.coerceIn(1, 30)
        val totalSeconds = graceMinutes * 60
        OverBoltDebugLogger.log("AUTO-TRIP", "GRACE_START", "$reason — waiting ${graceMinutes}m debounce")

        graceCountdownJob?.cancel()
        graceCountdownJob = scope.launch {
            var remaining = totalSeconds
            while (isActive && remaining > 0) {
                _state.update {
                    it.copy(
                        phase = AutoTripDaemonPhase.GRACE_DEBOUNCE,
                        triggerReason = "$reason • Auto-saving in ${remaining}s unless driving resumes",
                        graceRemainingSeconds = remaining
                    )
                }
                delay(1_000L)
                remaining--
            }
            if (isActive) {
                finalizeActiveAutoTrip(forceSaveEvenIfShort = false)
            }
        }
    }

    private fun finalizeActiveAutoTrip(forceSaveEvenIfShort: Boolean) {
        unregisterActiveGps()
        val snap = _state.value
        val s = settingsProvider()
        val t = telemetryProvider()
        val tags = parseGeofenceTags(s.savedGeofenceTagsJson)

        val endLatVal = snap.lastKnownLat ?: startLat ?: 0.0
        val endLngVal = snap.lastKnownLng ?: startLng ?: 0.0
        val startLatVal = startLat ?: endLatVal
        val startLngVal = startLng ?: endLngVal

        val endTag = if (snap.lastKnownLat != null && snap.lastKnownLng != null) {
            findMatchingGeofence(snap.lastKnownLat, snap.lastKnownLng, tags)
        } else {
            null
        }
        val startTag = snap.departureGeofenceTag

        val endOdo = t.odometerMiles.takeIf { it > 0.0 }
        val odoDelta = if (startOdoSnapshot != null && endOdo != null && endOdo >= startOdoSnapshot!!) {
            endOdo - startOdoSnapshot!!
        } else {
            0.0
        }

        val obdMiles = max(odoDelta, max(peakObservedObdMiles, t.activeTripMiles))
        val bestMiles = if (obdMiles >= 0.1) obdMiles else snap.accumulatedGpsMiles

        if (bestMiles >= MIN_AUTO_TRIP_MILES || (forceSaveEvenIfShort && bestMiles > 0.02)) {
            val (fallbackCls, fallbackPurpose) = defaultJobClassificationProvider()
            val resolvedCls = resolveAutoTripClassification(
                startTag = startTag,
                endTag = endTag,
                homeOfficeQualified = s.homeOfficeQualified,
                fallback = fallbackCls
            )
            val startLbl = startTag?.label ?: "Auto Departure"
            val endLbl = endTag?.label ?: "Auto Arrival"
            val purpose = when {
                startTag?.role == GeofenceTagRole.WORK || endTag?.role == GeofenceTagRole.WORK -> {
                    if (s.homeOfficeQualified) "IRS Pub 463 Home-Office Qualified Work Leg ($startLbl → $endLbl)"
                    else "Workplace Commute ($startLbl → $endLbl)"
                }
                else -> "$fallbackPurpose ($startLbl → $endLbl)"
            }

            val resolvedNetKwh = when {
                peakObservedNetKwh > 0.02 -> peakObservedNetKwh
                t.activeTripNetKwh > 0.02 -> t.activeTripNetKwh
                else -> max(0.05, bestMiles / 4.0)
            }
            val resolvedRegenKwh = when {
                peakObservedRegenKwh > 0.0 -> peakObservedRegenKwh
                t.activeTripRegenKwh > 0.0 -> t.activeTripRegenKwh
                else -> resolvedNetKwh * 0.14
            }

            val endMs = System.currentTimeMillis()
            val startMs = snap.activeTripStartEpochMs.takeIf { it in 1L until endMs }
                ?: (endMs - 600_000L)
            val payload = CompletedAutoTripPayload(
                startEpochMs = startMs,
                endEpochMs = max(startMs + 1_000L, endMs),
                milesDriven = bestMiles,
                netKwhConsumed = resolvedNetKwh,
                regenKwhCaptured = resolvedRegenKwh,
                startLat = startLatVal,
                startLng = startLngVal,
                endLat = endLatVal,
                endLng = endLngVal,
                startLabel = startLbl,
                endLabel = endLbl,
                startOdo = startOdoSnapshot,
                endOdo = endOdo,
                classification = resolvedCls,
                businessPurpose = purpose,
                sourceType = if (usedLiveObdDuringTrip) TripSourceType.LIVE_BOLT_OBD else TripSourceType.LIVE_GPS_ONLY,
                routePoints = activeRoutePoints.toList()
            )
            OverBoltDebugLogger.log(
                "AUTO-TRIP",
                "TRIP_SAVED",
                "Auto-logged ${String.format(Locale.US, "%.2f", bestMiles)} mi ($startLbl -> $endLbl, ${resolvedCls.name})"
            )
            onResetObdTripAccumulators()
            onAutoTripCompleted(payload)
            if (endTag != null) {
                handleGeofenceArrivalAutomations(endTag, s)
            }
        } else {
            OverBoltDebugLogger.log(
                "AUTO-TRIP",
                "TRIP_DISCARDED_SHORT",
                "Ignored micro-movement (${String.format(Locale.US, "%.3f", bestMiles)} mi < $MIN_AUTO_TRIP_MILES mi)"
            )
            onResetObdTripAccumulators()
            if (forceSaveEvenIfShort) {
                onStatusMessage("Auto-trip cancelled (< 0.02 mi moved).")
            }
        }

        activeRoutePoints.clear()
        startLat = null
        startLng = null
        lastBreadcrumbLat = null
        lastBreadcrumbLng = null
        startOdoSnapshot = null
        peakObservedObdMiles = 0.0
        peakObservedNetKwh = 0.0
        peakObservedRegenKwh = 0.0
        usedLiveObdDuringTrip = false

        _state.update {
            it.copy(
                phase = if (s.autoBackgroundTripEnabled) AutoTripDaemonPhase.LOW_POWER_STANDBY else AutoTripDaemonPhase.DISABLED,
                triggerReason = "Low-power standby (ready for next drive)",
                departureGeofenceTag = null,
                activeTripStartEpochMs = 0L,
                graceRemainingSeconds = 0,
                accumulatedGpsMiles = 0.0,
                breadcrumbCount = 0
            )
        }
    }

    private fun registerBluetoothReceiverIfNeeded() {
        if (receiverRegistered) return
        runCatching {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            }
            ContextCompat.registerReceiver(
                context,
                bluetoothReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        }.onFailure { err ->
            OverBoltDebugLogger.log("AUTO-TRIP", "BT_RECEIVER_WARN", "Could not register BT ACL receiver: ${err.message}")
        }
    }

    private fun unregisterBluetoothReceiver() {
        if (!receiverRegistered) return
        runCatching { context.unregisterReceiver(bluetoothReceiver) }
        receiverRegistered = false
    }

    @SuppressLint("MissingPermission")
    private fun registerStandbyListenersIfNeeded() {
        if (passiveListenersRegistered || !hasAnyLocationPermission(context)) return
        val lm = locationManager ?: return
        runCatching {
            if (lm.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER,
                    15_000L,
                    25f,
                    standbyLocationListener,
                    Looper.getMainLooper()
                )
            }
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                // Ultra-low-power 60s / 75m cell & Wi-Fi coarse geofence monitor
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    60_000L,
                    75f,
                    standbyLocationListener,
                    Looper.getMainLooper()
                )
            }
            passiveListenersRegistered = true
        }.onFailure { err ->
            OverBoltDebugLogger.log("AUTO-TRIP", "LOC_STANDBY_WARN", "Standby location listener skipped: ${err.message}")
        }
    }

    private fun unregisterStandbyListeners() {
        if (!passiveListenersRegistered) return
        runCatching { locationManager?.removeUpdates(standbyLocationListener) }
        passiveListenersRegistered = false
    }

    @SuppressLint("MissingPermission")
    private fun registerActiveGpsIfPermitted() {
        if (activeGpsRegistered || !hasFineLocationPermission(context)) return
        val lm = locationManager ?: return
        runCatching {
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    5_000L,
                    15f,
                    activeGpsLocationListener,
                    Looper.getMainLooper()
                )
                activeGpsRegistered = true
            }
        }.onFailure { err ->
            OverBoltDebugLogger.log("AUTO-TRIP", "GPS_ACTIVE_WARN", "Active GPS promotion skipped: ${err.message}")
        }
    }

    private fun unregisterActiveGps() {
        if (!activeGpsRegistered) return
        runCatching { locationManager?.removeUpdates(activeGpsLocationListener) }
        activeGpsRegistered = false
    }

    @SuppressLint("MissingPermission")
    private fun seedInitialLastKnownLocation(settings: OverBoltSettings) {
        if (_state.value.lastKnownLat != null || !hasAnyLocationPermission(context)) return
        val coords = resolveCurrentCoordinates() ?: return
        val tags = parseGeofenceTags(settings.savedGeofenceTagsJson)
        val matched = findMatchingGeofence(coords.first, coords.second, tags)
        _state.update {
            it.copy(
                lastKnownLat = coords.first,
                lastKnownLng = coords.second,
                currentGeofenceTag = matched
            )
        }
    }

    fun release() {
        graceCountdownJob?.cancel()
        graceCountdownJob = null
        unregisterActiveGps()
        unregisterStandbyListeners()
        unregisterBluetoothReceiver()
    }

    companion object {
        const val MIN_AUTO_TRIP_MILES = 0.20
        private const val METERS_PER_MILE = 1609.344
        private const val MAX_ROUTE_POINTS_PER_TRIP = 3_600

        fun hasFineLocationPermission(context: Context): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun hasAnyLocationPermission(context: Context): Boolean {
            return hasFineLocationPermission(context) ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
        }

        fun hasBluetoothConnectPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun parseGeofenceTags(rawJson: String): List<SavedGeofenceTag> {
            if (rawJson.isBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(rawJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val label = obj.optString("label", "").trim()
                        val lat = obj.optDouble("latitude", Double.NaN)
                        val lng = obj.optDouble("longitude", Double.NaN)
                        if (label.isBlank() || lat.isNaN() || lng.isNaN()) continue
                        val role = runCatching {
                            GeofenceTagRole.valueOf(obj.optString("role", "CUSTOM").uppercase(Locale.US))
                        }.getOrDefault(GeofenceTagRole.CUSTOM)
                        add(
                            SavedGeofenceTag(
                                id = obj.optString("id", "geo_$i").ifBlank { "geo_$i" },
                                label = label,
                                role = role,
                                latitude = lat,
                                longitude = lng,
                                radiusMeters = obj.optInt("radiusMeters", 85).coerceIn(25, 1500)
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
        }

        fun isValidCoordinate(lat: Double, lng: Double): Boolean {
            if (!lat.isFinite() || !lng.isFinite()) return false
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return false
            // Reject Null Island (0.0, 0.0) uninitialized GPS / mock stub coordinates
            if (kotlin.math.abs(lat) < 0.0001 && kotlin.math.abs(lng) < 0.0001) return false
            return true
        }

        /**
         * Inserts a new geofence tag or updates an existing tag in-place if `(label, role)` match
         * case-insensitively, preventing duplicate overlapping anchors when re-pinning a site.
         */
        fun upsertGeofenceTag(
            existing: List<SavedGeofenceTag>,
            newTag: SavedGeofenceTag
        ): List<SavedGeofenceTag> {
            val matchIndex = existing.indexOfFirst {
                it.role == newTag.role && it.label.equals(newTag.label.trim(), ignoreCase = true)
            }
            return if (matchIndex >= 0) {
                existing.mapIndexed { idx, cur ->
                    if (idx == matchIndex) newTag.copy(id = cur.id, label = newTag.label.trim()) else cur
                }
            } else {
                existing + newTag.copy(label = newTag.label.trim())
            }
        }

        fun serializeGeofenceTags(tags: List<SavedGeofenceTag>): String {
            val arr = JSONArray()
            tags.filter { isValidCoordinate(it.latitude, it.longitude) }.forEach { tag ->
                arr.put(
                    JSONObject().apply {
                        put("id", tag.id)
                        put("label", tag.label)
                        put("role", tag.role.name)
                        put("latitude", tag.latitude)
                        put("longitude", tag.longitude)
                        put("radiusMeters", tag.radiusMeters.coerceIn(25, 1500))
                    }
                )
            }
            return arr.toString()
        }

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            return r * c
        }

        /**
         * Returns the closest saved geofence whose radius encompasses `(lat, lng)`, or `null`.
         */
        fun findMatchingGeofence(
            lat: Double,
            lng: Double,
            tags: List<SavedGeofenceTag>
        ): SavedGeofenceTag? {
            return tags
                .map { tag -> tag to haversineMeters(lat, lng, tag.latitude, tag.longitude) }
                .filter { (tag, distMeters) -> distMeters <= tag.radiusMeters }
                .minByOrNull { (_, distMeters) -> distMeters }
                ?.first
        }

        /**
         * Matches a Bluetooth Classic / BLE device against the user's saved Vgate MAC address,
         * active hardware profile speaker name, or comma-separated car Bluetooth trigger keywords.
         */
        fun matchesCarOrVgateBluetooth(
            deviceName: String?,
            macAddress: String?,
            settings: OverBoltSettings
        ): Boolean {
            val savedMac = settings.vgateMacAddress.trim()
            if (savedMac.isNotEmpty() && !macAddress.isNullOrBlank() &&
                savedMac.equals(macAddress.trim(), ignoreCase = true)
            ) {
                return true
            }
            val cleanName = deviceName?.trim().orEmpty()
            if (cleanName.isEmpty()) return false

            val speaker = settings.profileSpeakerName.trim()
            if (speaker.isNotEmpty() && cleanName.contains(speaker, ignoreCase = true)) {
                return true
            }

            val patterns = settings.carBluetoothTriggerNamesCsv
                .split(",")
                .map { it.trim() }
                .filter { it.length >= 2 }

            return patterns.any { token -> cleanName.contains(token, ignoreCase = true) }
        }

        /**
         * Applies IRS Pub 463 Home-Office Commuting Rules when departing/arriving between tagged
         * `OVERNIGHT_HOME` and `WORK` geofences:
         * - `OVERNIGHT_HOME <-> WORK` is `COMMUTE` unless `homeOfficeQualified == true`, in which
         *   case it qualifies as `BUSINESS`.
         * - Trips between `WORK` and `CUSTOM` / another `WORK` site classify as `BUSINESS`.
         */
        fun resolveAutoTripClassification(
            startTag: SavedGeofenceTag?,
            endTag: SavedGeofenceTag?,
            homeOfficeQualified: Boolean,
            fallback: TripClassification
        ): TripClassification {
            val startRole = startTag?.role
            val endRole = endTag?.role
            val isHomeToWorkOrBack =
                (startRole == GeofenceTagRole.OVERNIGHT_HOME && endRole == GeofenceTagRole.WORK) ||
                    (startRole == GeofenceTagRole.WORK && endRole == GeofenceTagRole.OVERNIGHT_HOME)

            if (isHomeToWorkOrBack) {
                return if (homeOfficeQualified) TripClassification.BUSINESS else TripClassification.COMMUTE
            }
            if (startRole == GeofenceTagRole.WORK && (endRole == GeofenceTagRole.WORK || endRole == GeofenceTagRole.CUSTOM)) {
                return TripClassification.BUSINESS
            }
            if (endRole == GeofenceTagRole.WORK && startRole == null) {
                return if (homeOfficeQualified) TripClassification.BUSINESS else TripClassification.COMMUTE
            }
            return fallback
        }
    }
}
