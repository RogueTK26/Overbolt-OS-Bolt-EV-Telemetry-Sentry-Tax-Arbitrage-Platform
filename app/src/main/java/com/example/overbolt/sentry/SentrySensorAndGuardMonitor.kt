package com.example.overbolt.sentry

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.obd.ScannedBleDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * =========================================================================================
 * OVERBOLT OS — 3-LAYER MOVEMENT DETECTOR, HARDWARE HEALTH GUARD & FALSE-POSITIVE SHIELD
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * How does a phone parked on a dashboard know the difference between wind shaking the car,
 * your daughter walking up to grab her backpack, and a tow truck lifting the car?
 * This monitor combines four real hardware signals:
 *
 *   1. Accelerometer Tilt & Shock (`Sensor.TYPE_ACCELEROMETER`):
 *      At rest, Earth's gravity pulls downward at 1.0G (`9.81 m/s²`). We calculate the total
 *      3D vector magnitude `sqrt(x² + y² + z²) / 9.81` and watch for sudden deviation
 *      (`deltaG >= shockThresholdG`) caused by a door slam, glass smash, or tow jack.
 *   2. GPS Parked Geofence Drift (`LocationManager` + Haversine formula):
 *      The moment Sentry arms, we save your parked GPS anchor. If the car drifts more than
 *      your chosen radius (e.g. 35 meters) — even with the ignition OFF on a flatbed tow
 *      truck — a theft emergency video clip is immediately recorded and sent!
 *   3. Thermal, Phone Battery & 12V Protection Guard:
 *      Parked dashboards get hot in summer sun. We read Android's sticky `ACTION_BATTERY_CHANGED`
 *      broadcast and auto-pause Sentry above 45°C, below 20% unplugged phone battery, or if
 *      your EV's 12V auxiliary battery drops under 12.2V.
 *   4. False-Positive Shield (Trusted BLE Allowlist & Timed Family Pass):
 *      Before alerting on camera motion, we check whether a trusted phone/watch BLE device is
 *      nearby or whether you granted a timed "Family Pass" (10m / 30m) from your phone or watch.
 */
data class SentryHardwareGuardState(
    val phoneBatteryPercent: Int = 100,
    val phoneTempCelsius: Double = 28.0,
    val isPhoneCharging: Boolean = false,
    val liveAccelDeltaG: Double = 0.0,
    val parkedAnchorLat: Double = 0.0,
    val parkedAnchorLon: Double = 0.0,
    val currentLat: Double = 0.0,
    val currentLon: Double = 0.0,
    val geofenceDriftMeters: Double = 0.0,
    val isMonitoringSensors: Boolean = false,
    val safetyPauseReason: String? = null
)

class SentrySensorAndGuardMonitor(
    private val context: Context,
    private val onShockOrTiltDetected: (deltaG: Double) -> Unit,
    private val onGeofenceDriftDetected: (driftMeters: Double, lat: Double, lon: Double) -> Unit
) : SensorEventListener, LocationListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _state = MutableStateFlow(SentryHardwareGuardState())
    val state: StateFlow<SentryHardwareGuardState> = _state.asStateFlow()

    private var activeShockThresholdG = 0.35
    private var activeGeofenceRadiusMeters = 35.0
    private var lastShockTriggerMs = 0L
    private var lastDriftTriggerMs = 0L

    fun readPhoneBatteryAndThermal(
        bolt12vVolts: Double = 0.0,
        wirelessChargingGuard: Boolean = false
    ): SentryHardwareGuardState {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else 100
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
        val tempC = tempTenths / 10.0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val maxTempC = if (wirelessChargingGuard) 42.0 else 45.0

        val pauseReason = when {
            bolt12vVolts in 5.0..12.19 -> "HARD CUTOFF: 12V battery at ${String.format(Locale.US, "%.2f", bolt12vVolts)}V (<12.2V protection)"
            tempC > maxTempC -> "THERMAL PAUSE: Phone at ${String.format(Locale.US, "%.1f", tempC)}°C (>${maxTempC.toInt()}°C ${if (wirelessChargingGuard) "wireless-charge" else "sun"} guard)"
            pct < 20 && !charging -> "LOW BATTERY PAUSE: Spare phone at $pct% (<20% guard)"
            else -> null
        }

        val updated = _state.value.copy(
            phoneBatteryPercent = pct,
            phoneTempCelsius = tempC,
            isPhoneCharging = charging,
            safetyPauseReason = pauseReason
        )
        _state.value = updated
        return updated
    }

    fun startMonitoring(shockThresholdG: Double, geofenceRadiusMeters: Int) {
        activeShockThresholdG = shockThresholdG.coerceIn(0.10, 2.50)
        activeGeofenceRadiusMeters = geofenceRadiusMeters.toDouble().coerceIn(10.0, 500.0)
        readPhoneBatteryAndThermal()

        sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { accel ->
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
        }

        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

        if (hasFine || hasCoarse) {
            runCatching {
                val lastKnown = locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (lastKnown != null) {
                    _state.value = _state.value.copy(
                        parkedAnchorLat = lastKnown.latitude,
                        parkedAnchorLon = lastKnown.longitude,
                        currentLat = lastKnown.latitude,
                        currentLon = lastKnown.longitude,
                        geofenceDriftMeters = 0.0
                    )
                }
                if (locationManager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        8_000L,
                        5f,
                        this,
                        Looper.getMainLooper()
                    )
                } else if (locationManager?.isProviderEnabled(LocationManager.NETWORK_PROVIDER) == true) {
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        15_000L,
                        10f,
                        this,
                        Looper.getMainLooper()
                    )
                }
            }
        }
        _state.value = _state.value.copy(isMonitoringSensors = true)
    }

    fun stopMonitoring() {
        runCatching { sensorManager?.unregisterListener(this) }
        runCatching { locationManager?.removeUpdates(this) }
        _state.value = _state.value.copy(isMonitoringSensors = false)
    }

    fun fetchCurrentBestLocation(): Pair<Double, Double> {
        val cur = _state.value
        if (cur.currentLat != 0.0 || cur.currentLon != 0.0) return cur.currentLat to cur.currentLon
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return 0.0 to 0.0
        val loc = runCatching {
            locationManager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }.getOrNull() ?: return 0.0 to 0.0
        _state.value = _state.value.copy(currentLat = loc.latitude, currentLon = loc.longitude)
        return loc.latitude to loc.longitude
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val totalG = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
        val deltaG = abs(totalG - 1.0)
        _state.value = _state.value.copy(liveAccelDeltaG = deltaG)

        val now = System.currentTimeMillis()
        if (deltaG >= activeShockThresholdG && now - lastShockTriggerMs > 20_000L) {
            lastShockTriggerMs = now
            onShockOrTiltDetected(deltaG)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onLocationChanged(location: Location) {
        val cur = _state.value
        val anchorLat = if (cur.parkedAnchorLat == 0.0) location.latitude else cur.parkedAnchorLat
        val anchorLon = if (cur.parkedAnchorLon == 0.0) location.longitude else cur.parkedAnchorLon
        val driftM = haversineMeters(anchorLat, anchorLon, location.latitude, location.longitude)
        _state.value = cur.copy(
            parkedAnchorLat = anchorLat,
            parkedAnchorLon = anchorLon,
            currentLat = location.latitude,
            currentLon = location.longitude,
            geofenceDriftMeters = driftM
        )
        val now = System.currentTimeMillis()
        if (driftM >= activeGeofenceRadiusMeters && now - lastDriftTriggerMs > 30_000L) {
            lastDriftTriggerMs = now
            onGeofenceDriftDetected(driftM, location.latitude, location.longitude)
        }
    }

    @Deprecated("Deprecated in Android API 29")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    companion object {
        fun isFamilyPassActive(settings: OverBoltSettings, nowMs: Long = System.currentTimeMillis()): Boolean {
            return settings.familyPassUntilMs > nowMs
        }

        fun familyPassRemainingMinutes(settings: OverBoltSettings, nowMs: Long = System.currentTimeMillis()): Int {
            val remainingMs = settings.familyPassUntilMs - nowMs
            if (remainingMs <= 0L) return 0
            return ((remainingMs + 59_999L) / 60_000L).toInt()
        }

        fun isTrustedBleNearby(
            discoveredDevices: List<ScannedBleDevice>,
            settings: OverBoltSettings
        ): Boolean {
            val allowlist = settings.trustedBleAddressesCsv
                .split(",", "\n", ";")
                .map { it.trim().uppercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            if (allowlist.isEmpty()) return false
            return discoveredDevices.any { dev ->
                dev.address.uppercase() in allowlist ||
                    allowlist.any { token -> dev.name.uppercase().contains(token) }
            }
        }

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * r * atan2(sqrt(a), sqrt(1 - a))
        }
    }
}
