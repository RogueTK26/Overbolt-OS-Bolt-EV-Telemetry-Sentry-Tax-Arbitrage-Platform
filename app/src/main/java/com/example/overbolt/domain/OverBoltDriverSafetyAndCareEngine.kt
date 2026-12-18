package com.example.overbolt.domain

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.overbolt.data.local.TouPeriodType
import com.example.overbolt.data.local.UtilityTouRateEntity
import com.example.overbolt.obd.ScannedBleDevice
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * =========================================================================================
 * OVERBOLT OS v2.0 — DRIVER SAFETY, ENERGY GUARD, GIG SCREENER & SENSORY CARE ENGINE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Pure Kotlin domain logic & real Android hardware sensor monitors for the v2.0 cockpit suite:
 *   1. **200Hz Z-Axis Pothole & Road-Damage Logger** (`PotholeZAxisSensorMonitor`): listens to
 *      Android's real `Sensor.TYPE_LINEAR_ACCELERATION` (gravity already removed by the phone's
 *      IMU sensor fusion) and logs vertical suspension impacts >= 2.2G (`21.58 m/s²`).
 *   2. **Dawn Photophobia Glare Guard**: flags low-angle horizon sunrise/sunset windows when
 *      glare sensitivity peaks so the cockpit can engage a warm amber low-glare shield.
 *   3. **Weekday TOU Peak Charging Guard**: checks saved `UtilityTouRateEntity` `ON_PEAK` rules
 *      (or default Mon–Fri 3:00–7:00 PM) to warn against expensive peak-rate charging.
 *   4. **Gig Offer Net-Profit & IRS Tax Shelter Screener**: instant accept/decline math using
 *      your real Bolt EV FIFO blended $/kWh and IRS standard mileage deduction.
 *   5. **BLE Guardian Proximity Tag Evaluator**: watches real BLE scan RSSI for a user-configured
 *      beacon/tag name or MAC substring (strictly opt-in, zero hardcoded device IDs).
 *   6. **Generic Multi-Gate Timing Firewall Checklist**: user-configurable local checklist stored
 *      strictly in DataStore JSON (zero hardcoded personal milestones in public source code).
 */

data class PotholeHitEvent(
    val id: Long = System.currentTimeMillis(),
    val timestampEpochMs: Long,
    val peakVerticalG: Double,
    val speedMphAtImpact: Double,
    val severityLabel: String // "MODERATE (2.2-3.5G)" | "SEVERE (>=3.5G)"
)

data class DawnGlareAssessment(
    val riskLevel: String, // "HIGH_DAWN_GLARE" | "MODERATE_DUSK_GLARE" | "LOW_GLARE"
    val summary: String,
    val recommendAmberGuard: Boolean
)

data class TouPeakGuardStatus(
    val isOnPeakNow: Boolean,
    val activeWindowLabel: String,
    val activeRatePerKwh: Double,
    val recommendation: String
)

data class GigOfferEvaluation(
    val payoutUsd: Double,
    val miles: Double,
    val minutes: Int,
    val electricityCostUsd: Double,
    val irsTaxShelterUsd: Double,
    val netCashProfitUsd: Double,
    val effectiveHourlyRateUsd: Double,
    val dollarsPerMile: Double,
    val verdict: String // "STRONG_ACCEPT" | "BORDERLINE" | "DECLINE"
)

data class GuardianTagStatus(
    val state: String, // "UNCONFIGURED" | "SAFE_IN_RANGE" | "WEAK_SIGNAL" | "OUT_OF_RANGE_ALERT"
    val matchedLabel: String,
    val rssiDbm: Int?,
    val summary: String
)

data class TimingFirewallGateItem(
    val id: String,
    val title: String,
    val completed: Boolean
)

object OverBoltDriverSafetyAndCareEngine {

    private const val STANDARD_GRAVITY_MPS2 = 9.80665
    const val POTHOLE_THRESHOLD_G = 2.20

    /**
     * Evaluates whether the current local clock window corresponds to low-angle sunrise/dawn
     * or late-afternoon glare when photophobic drivers benefit from a warm amber cockpit overlay.
     */
    fun evaluateDawnGlareRisk(now: Calendar = Calendar.getInstance()): DawnGlareAssessment {
        val minuteOfDay = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return when {
            minuteOfDay in (5 * 60 + 30)..(8 * 60 + 45) -> DawnGlareAssessment(
                riskLevel = "HIGH_DAWN_GLARE",
                summary = "Low-angle dawn horizon sun window (5:30–8:45 AM). Warm Amber Glare Guard recommended.",
                recommendAmberGuard = true
            )
            minuteOfDay in (16 * 60 + 45)..(19 * 60 + 45) -> DawnGlareAssessment(
                riskLevel = "MODERATE_DUSK_GLARE",
                summary = "Low-angle late-afternoon sun window. Amber Glare Guard reduces blue-light eye strain.",
                recommendAmberGuard = true
            )
            else -> DawnGlareAssessment(
                riskLevel = "LOW_GLARE",
                summary = "Outside peak horizon glare window. Manual Amber Glare Guard remains available anytime.",
                recommendAmberGuard = false
            )
        }
    }

    /**
     * Checks saved `UtilityTouRateEntity` tiers (specifically `ON_PEAK` rows) to warn if the
     * driver is currently inside an expensive weekday peak window (e.g. Mon–Fri 3:00–7:00 PM).
     */
    fun evaluateTouPeakChargingGuard(
        touRates: List<UtilityTouRateEntity>,
        isCurrentlyCharging: Boolean,
        now: Calendar = Calendar.getInstance()
    ): TouPeakGuardStatus {
        val dayOfWeek = now.get(Calendar.DAY_OF_WEEK)
        val isWeekday = dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
        val hour = now.get(Calendar.HOUR_OF_DAY)

        val peakRule = touRates.firstOrNull {
            !it.isWeekendRate && it.periodType == TouPeriodType.ON_PEAK
        }
        val peakStart = peakRule?.startHour24 ?: 15
        val peakEnd = peakRule?.endHour24 ?: 19
        val peakRate = peakRule?.ratePerKwhUsd ?: 0.24
        val offPeakRate = touRates.firstOrNull {
            it.periodType == TouPeriodType.SUPER_OFF_PEAK || it.periodType == TouPeriodType.OFF_PEAK
        }?.ratePerKwhUsd ?: 0.14

        val inPeakWindow = isWeekday && hour in peakStart until peakEnd
        val windowStr = String.format(Locale.US, "Mon–Fri %02d:00–%02d:00", peakStart, peakEnd)

        return if (inPeakWindow) {
            TouPeakGuardStatus(
                isOnPeakNow = true,
                activeWindowLabel = "ON-PEAK ACTIVE ($windowStr)",
                activeRatePerKwh = peakRate,
                recommendation = if (isCurrentlyCharging) {
                    "WARNING: Currently charging during ON-PEAK ($${String.format(Locale.US, "%.2f", peakRate)}/kWh)! Delay charging until ${peakEnd}:00 to save ~${((peakRate - offPeakRate) / peakRate * 100).toInt()}%."
                } else {
                    "ON-PEAK tariff active ($${String.format(Locale.US, "%.2f", peakRate)}/kWh). Use Bolt Delayed Charging for ${peakEnd}:00+."
                }
            )
        } else {
            TouPeakGuardStatus(
                isOnPeakNow = false,
                activeWindowLabel = "OFF-PEAK SAFE ($windowStr avoided)",
                activeRatePerKwh = offPeakRate,
                recommendation = "Safe to charge now at off-peak rate (~$${String.format(Locale.US, "%.2f", offPeakRate)}/kWh)."
            )
        }
    }

    /**
     * Instant Gig Offer Net-Profit & IRS Tax Shelter Screener for Bolt EV delivery/rideshare offers.
     */
    fun evaluateGigOffer(
        payoutUsd: Double,
        miles: Double,
        minutes: Int,
        blendedElecRatePerKwh: Double,
        miPerKwh: Double = 3.9,
        irsRatePerMile: Double = 0.725
    ): GigOfferEvaluation {
        val safeMiles = miles.coerceAtLeast(0.1)
        val safeMins = minutes.coerceAtLeast(1)
        val safeEff = miPerKwh.coerceIn(1.5, 8.0)

        val kwhNeeded = safeMiles / safeEff
        val elecCost = kwhNeeded * blendedElecRatePerKwh.coerceAtLeast(0.0)
        val irsDeduction = safeMiles * irsRatePerMile
        val netProfit = payoutUsd - elecCost
        val hourly = (netProfit / (safeMins / 60.0))
        val perMile = payoutUsd / safeMiles

        val verdict = when {
            hourly >= 24.0 && perMile >= 1.50 -> "STRONG_ACCEPT"
            hourly >= 16.0 -> "BORDERLINE"
            else -> "DECLINE"
        }

        return GigOfferEvaluation(
            payoutUsd = payoutUsd,
            miles = safeMiles,
            minutes = safeMins,
            electricityCostUsd = elecCost,
            irsTaxShelterUsd = irsDeduction,
            netCashProfitUsd = netProfit,
            effectiveHourlyRateUsd = hourly,
            dollarsPerMile = perMile,
            verdict = verdict
        )
    }

    /**
     * Matches real scanned BLE beacons/tags against a user-configured guardian tag name or MAC prefix.
     * Enforces canonical RSSI bands:
     *  - `SAFE_IN_RANGE`: `rssi > -78 dBm`
     *  - `WEAK_SIGNAL`: `rssi in -90..-78 dBm` (or temporarily unseen <= 12s after prior sighting)
     *  - `OUT_OF_RANGE_ALERT`: `rssi < -90 dBm` or missing `> 12s`
     */
    fun evaluateGuardianTag(
        discoveredDevices: List<ScannedBleDevice>,
        configuredTagFilter: String,
        lastSeenEpochMs: Long? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        missingTimeoutMs: Long = 12_000L
    ): GuardianTagStatus {
        val filter = configuredTagFilter.trim()
        if (filter.isBlank()) {
            return GuardianTagStatus(
                state = "UNCONFIGURED",
                matchedLabel = "Not Set",
                rssiDbm = null,
                summary = "Enter a BLE beacon name or MAC substring (e.g. Tile, AirTag/Beacon, wearable) to monitor cabin/walk-away proximity."
            )
        }
        val match = discoveredDevices.firstOrNull { dev ->
            dev.name.contains(filter, ignoreCase = true) ||
                dev.address.contains(filter, ignoreCase = true)
        }
        return when {
            match == null -> {
                val elapsedMs = if (lastSeenEpochMs != null) (nowEpochMs - lastSeenEpochMs).coerceAtLeast(0L) else null
                if (elapsedMs != null && elapsedMs <= missingTimeoutMs) {
                    GuardianTagStatus(
                        state = "WEAK_SIGNAL",
                        matchedLabel = filter,
                        rssiDbm = null,
                        summary = "Guardian tag '$filter' momentarily missing (${elapsedMs / 1000L}s <= 12s grace)."
                    )
                } else {
                    GuardianTagStatus(
                        state = "OUT_OF_RANGE_ALERT",
                        matchedLabel = filter,
                        rssiDbm = null,
                        summary = "Guardian BLE tag '$filter' out of range or missing > 12s. Tap Scan BLE to refresh."
                    )
                }
            }
            match.rssi < -90 -> GuardianTagStatus(
                state = "OUT_OF_RANGE_ALERT",
                matchedLabel = "${match.name} (${match.address})",
                rssiDbm = match.rssi,
                summary = "OUT OF RANGE (${match.rssi} dBm < -90 dBm) — guardian tag is far from vehicle!"
            )
            match.rssi <= -78 -> GuardianTagStatus(
                state = "WEAK_SIGNAL",
                matchedLabel = "${match.name} (${match.address})",
                rssiDbm = match.rssi,
                summary = "Signal weakening (${match.rssi} dBm, -78..-90 dBm) — tag is moving farther from the vehicle."
            )
            else -> GuardianTagStatus(
                state = "SAFE_IN_RANGE",
                matchedLabel = "${match.name} (${match.address})",
                rssiDbm = match.rssi,
                summary = "Guardian tag confirmed in close cabin range (${match.rssi} dBm > -78 dBm)."
            )
        }
    }

    /**
     * Parses the user's local generic Multi-Gate Timing Firewall checklist from DataStore JSON.
     * Ships with neutral, PII-free template gates that the user can rename, toggle, add, or delete.
     */
    fun parseTimingFirewallGates(rawJson: String): List<TimingFirewallGateItem> {
        val parsed = runCatching {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "gate_$i")
                    val title = obj.optString("title", "").trim()
                    if (title.isNotBlank()) {
                        add(TimingFirewallGateItem(id, title, obj.optBoolean("completed", false)))
                    }
                }
            }
        }.getOrDefault(emptyList())

        return parsed.ifEmpty {
            listOf(
                TimingFirewallGateItem("gate_1", "Gate 1: Backup & SHA-256 Verify Vault Archive", false),
                TimingFirewallGateItem("gate_2", "Gate 2: Review Quarterly Odometer & Schedule C Ledger", false),
                TimingFirewallGateItem("gate_3", "Gate 3: Verify FLSA Shift Logs & Export MRE 902(14) PDF", false)
            )
        }
    }

    fun serializeTimingFirewallGates(items: List<TimingFirewallGateItem>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("completed", item.completed)
            })
        }
        return arr.toString()
    }
}

/**
 * Real Android IMU hardware monitor using `Sensor.TYPE_LINEAR_ACCELERATION` at maximum sampling
 * rate (~200Hz on OnePlus 13 / Snapdragon 8 Elite) to capture sharp vertical suspension shocks
 * (`>= 2.2G`) caused by severe potholes or road hazards.
 */
class PotholeZAxisSensorMonitor(
    context: Context,
    private val speedMphProvider: () -> Double,
    private val onPotholeDetected: (PotholeHitEvent) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val linearAccelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private var isRegistered = false
    private var lastTriggerMs = 0L

    fun start(): Boolean {
        val sensor = linearAccelSensor ?: return false
        if (isRegistered) return true
        isRegistered = sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_FASTEST)
        return isRegistered
    }

    fun stop() {
        if (isRegistered) {
            sensorManager.unregisterListener(this)
            isRegistered = false
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_LINEAR_ACCELERATION) return
        // Use the dominant vertical/jolt axis magnitude (covers portrait dash mount & flat mount)
        val verticalMps2 = maxOf(abs(event.values[1].toDouble()), abs(event.values[2].toDouble()))
        val gForce = verticalMps2 / 9.80665
        val now = System.currentTimeMillis()
        if (gForce >= OverBoltDriverSafetyAndCareEngine.POTHOLE_THRESHOLD_G && (now - lastTriggerMs) >= 1500L) {
            lastTriggerMs = now
            val sev = if (gForce >= 3.5) "SEVERE (>=3.5G)" else "MODERATE (2.2-3.5G)"
            onPotholeDetected(
                PotholeHitEvent(
                    timestampEpochMs = now,
                    peakVerticalG = gForce,
                    speedMphAtImpact = speedMphProvider(),
                    severityLabel = sev
                )
            )
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
