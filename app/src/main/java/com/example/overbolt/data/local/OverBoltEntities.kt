package com.example.overbolt.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/**
 * =========================================================================================
 * OVERBOLT OS — UNIFIED ROOM (SQLITE) DATABASE ENTITIES
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF ROOM ENTITIES:
 * In Android, Room creates real SQLite database tables right inside your OnePlus 13's
 * 512GB flash storage. Every `@Entity` data class below becomes one database table, and
 * every property inside the class becomes a column in that table.
 *
 * Because this app is 100% offline-first, your 2021 Chevrolet Bolt EV telemetry, IRS
 * Schedule C mileage audit log, Time-of-Use utility rate history, 96-cell battery health,
 * and IIWEY N5 dash cam clips work with zero cell signal and zero cloud subscriptions.
 */

// =========================================================================================
// ENUMS FOR STRICT TYPE SAFETY
// =========================================================================================
enum class TripClassification { BUSINESS, COMMUTE, PERSONAL, MEDICAL, CHARITY }
enum class TripSourceType { LIVE_BOLT_OBD, LIVE_GPS_ONLY, IMPORTED_TIMELINE, IMPORTED_ABRP, MANUAL }
enum class VerificationStatus { UNVERIFIED, OBD_ODOMETER_LOCKED, ROADS_API_SNAPPED, TIMELINE_OCR_MATCHED, MANUALLY_VERIFIED }
enum class OdometerLogType { JAN_1_START, DEC_31_END, PERIODIC_CHECK, BASELINE_23K_SNAPSHOT }
enum class ChargerType { WORK_FREE_L2, HOME_NEOCHARGE_L2, PUBLIC_L2, PUBLIC_DCFC }
enum class TouPeriodType { SUPER_OFF_PEAK, OFF_PEAK, MID_PEAK, ON_PEAK }
enum class SentryTriggerType { PERIODIC_SNAPSHOT, MOTION_PHOTO, GPS_DRIFT_TOW, ACCEL_SHOCK_TILT, OBD_SPEED_MOVEMENT, MANUAL_CAPTURE }
enum class SentryDeliveryStatus { QUEUED_WIFI, SENT_CELLULAR, SENT_WIFI, FAILED_RETRY }
enum class SentrySeverity { INFO, MOTION, THEFT_EMERGENCY }

/**
 * Room cannot store Kotlin Enums directly in SQLite columns without a TypeConverter.
 * These defensive converters map unknown future/legacy strings cleanly without crashing.
 */
class OverBoltTypeConverters {
    @TypeConverter fun fromTripClassification(v: TripClassification): String = v.name
    @TypeConverter fun toTripClassification(v: String): TripClassification =
        runCatching { TripClassification.valueOf(v) }.getOrDefault(TripClassification.PERSONAL)

    @TypeConverter fun fromTripSourceType(v: TripSourceType): String = v.name
    @TypeConverter fun toTripSourceType(v: String): TripSourceType =
        runCatching { TripSourceType.valueOf(v) }.getOrDefault(TripSourceType.MANUAL)

    @TypeConverter fun fromVerificationStatus(v: VerificationStatus): String = v.name
    @TypeConverter fun toVerificationStatus(v: String): VerificationStatus =
        runCatching { VerificationStatus.valueOf(v) }.getOrDefault(VerificationStatus.UNVERIFIED)

    @TypeConverter fun fromOdometerLogType(v: OdometerLogType): String = v.name
    @TypeConverter fun toOdometerLogType(v: String): OdometerLogType =
        runCatching { OdometerLogType.valueOf(v) }.getOrDefault(OdometerLogType.PERIODIC_CHECK)

    @TypeConverter fun fromChargerType(v: ChargerType): String = v.name
    @TypeConverter fun toChargerType(v: String): ChargerType =
        runCatching { ChargerType.valueOf(v) }.getOrDefault(ChargerType.PUBLIC_L2)

    @TypeConverter fun fromTouPeriodType(v: TouPeriodType): String = v.name
    @TypeConverter fun toTouPeriodType(v: String): TouPeriodType =
        runCatching { TouPeriodType.valueOf(v) }.getOrDefault(TouPeriodType.OFF_PEAK)

    @TypeConverter fun fromSentryTriggerType(v: SentryTriggerType): String = v.name
    @TypeConverter fun toSentryTriggerType(v: String): SentryTriggerType =
        runCatching { SentryTriggerType.valueOf(v) }.getOrDefault(SentryTriggerType.MANUAL_CAPTURE)

    @TypeConverter fun fromSentryDeliveryStatus(v: SentryDeliveryStatus): String = v.name
    @TypeConverter fun toSentryDeliveryStatus(v: String): SentryDeliveryStatus =
        runCatching { SentryDeliveryStatus.valueOf(v) }.getOrDefault(SentryDeliveryStatus.QUEUED_WIFI)

    @TypeConverter fun fromSentrySeverity(v: SentrySeverity): String = v.name
    @TypeConverter fun toSentrySeverity(v: String): SentrySeverity =
        runCatching { SentrySeverity.valueOf(v) }.getOrDefault(SentrySeverity.INFO)
}

// =========================================================================================
// 1. JOB PROFILES TABLE (W-2 Commute, Instacart, DoorDash, Amazon Flex, Personal)
// =========================================================================================
@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val defaultClassification: TripClassification,
    val defaultPurposeTemplate: String,
    val isTaxDeductible: Boolean,
    val isActive: Boolean = true
)

// =========================================================================================
// 2. MASTER TRIPS TABLE (IRS Pub 463 Four Pillars + Prius EV Telemetry + Gas/Electricity Audit)
// =========================================================================================
@Entity(
    tableName = "trips",
    foreignKeys = [
        ForeignKey(
            entity = JobEntity::class,
            parentColumns = ["id"],
            childColumns = ["jobId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("jobId"), Index("taxYear"), Index("startTimeEpochMs")]
)
data class TripEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val jobId: Long?,
    val taxYear: Int,

    // --- IRS Pub 463 Pillar 1 & 3: Timestamps & Privacy-Safe Locations ---
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long,
    val startLat: Double,
    val startLng: Double,
    val endLat: Double,
    val endLng: Double,
    val startLabel: String, // e.g., "Home", "Work ChargePoint", "Costco Instacart"
    val endLabel: String,

    // --- IRS Pub 463 Pillar 2: Mileage & Exact Bolt OBD2 Odometer Stamping ---
    val startOdometerMiles: Double?,      // From Bolt PID 22 00 A6 at shift out of Park
    val endOdometerMiles: Double?,        // From Bolt PID 22 00 A6 at shift into Park
    val rawDistanceMiles: Double,         // Haversine GPS or OBD delta
    val verifiedDistanceMiles: Double?,   // OBD Odometer Locked or Roads/OSRM Snapped

    // --- IRS Pub 463 Pillar 4: Classification, Mandatory Purpose & MileAudit Pro Extensions ---
    val classification: TripClassification,
    val businessPurposeNote: String,      // Mandatory for BUSINESS classification
    val isFirstLegOfDay: Boolean = false, // Home Office Commuting Rule enforcement
    val isLastLegOfDay: Boolean = false,
    val gracePeriodMinutes: Int = 5,      // Bluetooth / AA disconnect debounce window
    val ocrMatchBufferMinutes: Int = 45,  // Timestamp reconciliation window for OCR receipts
    val homeOfficeQualified: Boolean = false, // IRS Pub 463 Home Office commute legality toggle
    val sourceType: TripSourceType = TripSourceType.LIVE_BOLT_OBD,
    val verificationStatus: VerificationStatus = VerificationStatus.OBD_ODOMETER_LOCKED,

    // --- Feature #1, #2, #3: "Prius-Style" Bolt EV Energy & Efficiency Telemetry ---
    val startSocPercent: Double = 0.0,
    val endSocPercent: Double = 0.0,
    val netKwhConsumed: Double = 0.0,     // Total energy drained from the 65 kWh pack
    val regenKwhCaptured: Double = 0.0,   // Energy recaptured by L-mode / Regen Paddle
    val regenCaptureScorePercent: Double = 100.0, // % of braking done via Regen vs Friction pads
    val efficiencyMiPerKwh: Double = 0.0, // The Prius Hero Metric (e.g., 4.3 mi/kWh)
    val equivalentMpge: Double = 0.0,     // e.g., 4.3 * 33.705 = 144.9 MPGe
    val tractionMotorKwh: Double = 0.0,   // Energy used strictly to turn the wheels
    val cabinHvacKwh: Double = 0.0,       // Energy burned by 7.5 kW Heater + A/C
    val batteryHeaterKwh: Double = 0.0,   // Energy burned by 2.2 kW Battery Conditioner

    // --- Feature #4: Route Weather & Elevation Impact ---
    val netElevationGainFeet: Double = 0.0,
    val ambientTempFahrenheit: Double = 70.0,
    val windSpeedMph: Double = 0.0,
    val weatherConditionSummary: String = "Clear",

    // --- Feature #1 & #17: Paid vs. Free Electricity Cost & Gas Station Audit Trail ---
    val blendedElectricityRatePerKwh: Double = 0.0, // Pulled from FIFO Battery Energy Pool
    val paidElectricityCostUsd: Double = 0.0,       // What YOU actually paid out of pocket
    val freeWorkElectricityValueUsd: Double = 0.0,  // Value of free ChargePoint electrons used
    val gasReferencePricePerGal: Double = 3.50,     // Local gas price at time of trip
    val gasStationNameAndAddress: String = "N/A",   // Exact station used for comparison
    val gasPriceSourceCitation: String = "Default", // e.g., "EIA/Local Reference - 2026-12-12"
    val prius50MpgEquivalentCostUsd: Double = 0.0,  // What your old Prius would have cost
    val ice28MpgEquivalentCostUsd: Double = 0.0,    // What a normal 28 MPG gas car would have cost
    val irsDeductionValueUsd: Double = 0.0,         // e.g., miles * $0.725
    val netEvTaxArbitrageProfitUsd: Double = 0.0    // irsDeductionValueUsd - paidElectricityCostUsd
)

// =========================================================================================
// 3. HIGH-FREQUENCY 1Hz GPS + OBD TELEMETRY BREADCRUMBS (Feature #20: Black Box Replay Map)
// =========================================================================================
@Entity(
    tableName = "route_points",
    foreignKeys = [
        ForeignKey(
            entity = TripEntity::class,
            parentColumns = ["id"],
            childColumns = ["tripId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("tripId")]
)
data class RoutePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val timestampEpochMs: Long,
    val latitude: Double,
    val longitude: Double,
    val elevationMeters: Double = 0.0,
    val speedMps: Float = 0f,
    // Bolt OBD2 Black-Box Snapshot at this exact second (also used for Dash Cam HUD Overlay!)
    val instantPowerKw: Double = 0.0,          // Green = cruising, Red = high draw, Blue = Regen
    val hydraulicBrakeKpa: Double = 0.0,       // Detects physical brake pad use & hard braking
    val acceleratorPedalPercent: Double = 0.0,
    val steeringAngleDegrees: Double = 0.0,
    val longitudinalGForce: Double = 0.0       // Triggers automatic IIWEY N5 Dash Cam clip pull if < -0.6G
)

// =========================================================================================
// 4. VISITED EV CHARGER STATION DIRECTORY (User-requested quick reference & cost book)
// =========================================================================================
@Entity(tableName = "charger_stations")
data class ChargerStationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stationName: String,          // e.g., "Work ChargePoint Dock B", "Home NeoCharge"
    val networkName: String,          // "ChargePoint", "NeoCharge", "Electrify America", "EVgo"
    val chargerType: ChargerType,
    val latitude: Double,
    val longitude: Double,
    val isFreeCharging: Boolean,      // TRUE for your work ChargePoint!
    val defaultCostPerKwhUsd: Double, // $0.00 for work, or station rate, or linked to TOU table
    val sessionFeeUsd: Double = 0.0,
    val observedMaxKw: Double = 6.6,  // e.g., 6.6 kW L2 or 54.5 kW CCS1 DCFC
    val stallNotesAndTips: String = "",
    val lastVisitedEpochMs: Long = System.currentTimeMillis()
)

// =========================================================================================
// 5. HISTORICAL TIME-OF-USE (TOU) HOME UTILITY RATE ARCHIVE (Feature #1 & #17)
// =========================================================================================
@Entity(tableName = "utility_tou_rates")
data class UtilityTouRateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val utilityProviderName: String,   // e.g., "Home Utility"
    val ratePlanName: String,          // e.g., "EV-TOU-5"
    val effectiveStartDate: String,    // "YYYY-MM-DD" (supports full historical archival!)
    val effectiveEndDate: String,      // "YYYY-MM-DD" or "9999-12-31" for active plan
    val periodType: TouPeriodType,     // SUPER_OFF_PEAK, OFF_PEAK, ON_PEAK
    val isWeekendRate: Boolean,
    val startHour24: Int,              // 0..23 (e.g., 0 for Midnight)
    val endHour24: Int,                // 1..24 (e.g., 6 for 6:00 AM)
    val ratePerKwhUsd: Double          // e.g., 0.114 ($0.114/kWh)
)

// =========================================================================================
// 6. CHARGING SESSIONS & FIFO BATTERY ENERGY COST LEDGER (ChargePoint + NeoCharge + OBD)
// =========================================================================================
@Entity(
    tableName = "charge_sessions",
    indices = [Index("startTimeEpochMs"), Index("stationId")]
)
data class ChargeSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stationId: Long?,
    val stationName: String,
    val chargerType: ChargerType,
    val startTimeEpochMs: Long,
    val endTimeEpochMs: Long,
    val startSocPercent: Double,
    val endSocPercent: Double,
    val kwhAddedToPack: Double,        // Actual energy stored inside the battery
    val kwhBilledAtWall: Double,       // Wall draw (includes ~8-10% charging efficiency loss)
    val isFreeWorkSession: Boolean,    // TRUE = $0.00 out-of-pocket cost
    val paidCostUsd: Double,           // Actual dollars you paid
    val shadowMarketValueUsd: Double,  // What those free work kWh would have cost at home
    val effectiveCostPerKwhUsd: Double,// paidCostUsd / kwhAddedToPack
    // FIFO Pool State after this charge completes:
    val resultingPoolTotalKwh: Double,
    val resultingPoolBlendedRatePerKwh: Double,
    val importSource: String           // "LIVE_OBD", "CHARGEPOINT_OCR", "NEOCHARGE_CSV", "MANUAL"
)

// =========================================================================================
// 7. 23,000-MILE UNTOUCHED TRIP METER & LIFETIME BECM BASELINE VAULT
// =========================================================================================
@Entity(tableName = "vehicle_baseline_vault")
data class VehicleBaseline23kEntity(
    @PrimaryKey val id: Int = 1, // Singleton row preserving your ~23,000-mile milestone
    val capturedDateEpochMs: Long,
    val untouchedDashTripMiles: Double,      // Your ~23,000-mile continuous trip meter!
    val untouchedDashEfficiencyMiPerKwh: Double,
    val ecuTotalOdometerMiles: Double,
    val becmLifetimeKwhChargedAc: Double,
    val becmLifetimeKwhChargedDcfc: Double,
    val becmLifetimeKwhDischarged: Double,
    val becmLifetimeKwhRegen: Double,
    val initialMeasuredCapacityAh: Double,
    val initialMeasuredPackKwh: Double
)

// =========================================================================================
// 8. 96-CELL BATTERY HEALTH & 12V AUXILIARY DIAGNOSTIC LOGS (Feature #9, #10, #11)
// =========================================================================================
@Entity(tableName = "battery_health_logs")
data class BatteryHealth96CellEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampEpochMs: Long,
    val odometerMiles: Double,
    val measuredCapacityAh: Double,
    val estimatedUsableKwh: Double,
    val stateOfHealthPercent: Double,   // Compared against 65.0 kWh factory baseline
    val packTempFahrenheit: Double,
    val aux12vRestingVolts: Double,     // Monitors against IIWEY N5 24h parking mode drain
    val minCellVolts: Double,
    val maxCellVolts: Double,
    val cellDeltaMillivolts: Double,    // (maxCellVolts - minCellVolts) * 1000. (>40mV = Warning)
    val weakestCellGroupNumber: Int,    // Cell #1 through #96
    val all96CellVoltagesCsv: String,   // Comma-separated string of all 96 voltages for charts
    val activeDtcFaultCodesCsv: String, // Any check-engine or BECM trouble codes
    val alertEmailDispatched: Boolean = false
)

// =========================================================================================
// 9. IIWEY N5 4-CHANNEL DASH CAM CLIPS & SENTRY SNAPSHOTS (Feature #21)
// =========================================================================================
@Entity(tableName = "dash_cam_clips", indices = [Index("tripId")])
data class DashCamClipEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long?,
    val timestampEpochMs: Long,
    val triggerReason: String,          // "HARD_BRAKE_0.6G", "SENTRY_MOTION", "MANUAL_PULL"
    val peakDecelerationG: Double,
    val hydraulicBrakeKpaAtEvent: Double,
    val speedMphAtEvent: Double,
    val localFront2kFilePath: String,
    val localRear1080pFilePath: String?,
    val localLeftCabinFilePath: String?,
    val localRightCabinFilePath: String?,
    val isTelemetryHudBurnedIn: Boolean = false,
    val googleDriveBackupFileId: String? = null
)

// =========================================================================================
// 10. IRS SCHEDULE C ODOMETER LOGS & TAX RULES TABLES (From MileAudit Pro Core)
// =========================================================================================
@Entity(tableName = "odometer_logs")
data class OdometerLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vehicleName: String = "2021 Chevrolet Bolt EV",
    val taxYear: Int,
    val readingDate: String, // "YYYY-MM-DD"
    val odometerMiles: Double,
    val logType: OdometerLogType,
    val notes: String = ""
)

@Entity(tableName = "tax_rules")
data class TaxRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taxYear: Int,
    val effectiveStartDate: String, // "YYYY-MM-DD"
    val effectiveEndDate: String,   // "YYYY-MM-DD"
    val businessRatePerMile: Double,
    val medicalMovingRatePerMile: Double,
    val charityRatePerMile: Double
)

// =========================================================================================
// 11. ADAPTIVE SENTRY MODE EVENT & WI-FI OUTBOX LOG
// =========================================================================================
@Entity(tableName = "sentry_events", indices = [Index("timestampEpochMs"), Index("deliveryStatus")])
data class SentryEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampEpochMs: Long,
    val triggerType: SentryTriggerType,
    val severity: SentrySeverity,
    val summaryText: String,
    val localMediaPath: String?,
    val isVideoClip: Boolean = false,
    val gpsLat: Double = 0.0,
    val gpsLon: Double = 0.0,
    val aux12vVolts: Double = 0.0,
    val speedMph: Double = 0.0,
    val deliveryStatus: SentryDeliveryStatus = SentryDeliveryStatus.QUEUED_WIFI,
    val bytesTransferred: Long = 0L,
    val remoteTargetLabel: String = ""
)

// =========================================================================================
// 12. POLICE TRAFFIC STOP MODE & PRACTICE DRILL SESSION ARCHIVE
// =========================================================================================
@Entity(tableName = "traffic_stop_sessions", indices = [Index("startedAtMs")])
data class TrafficStopSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val isTestMode: Boolean = false,
    val startedAtMs: Long,
    val stoppedAtMs: Long? = null,
    val gpsLat: Double = 0.0,
    val gpsLon: Double = 0.0,
    val publicViewerUrl: String = "",
    val streamTargetsSummary: String = "",
    val socialPostResultsJson: String = "[]",
    val uploadedSegmentsCount: Int = 0,
    val preStopBufferSegmentsUploaded: Int = 0,
    val iiweyClipsQueuedCount: Int = 0,
    val stoppedByPrimaryPhoneVerified: Boolean = false,
    val notes: String = ""
)

// =========================================================================================
// 13. PRE-SHIFT TIMEWARP & CHARGEPOINT FLSA WAGE AUDIT LOGS (ROOM V3 — ZERO HARDCODED PII)
// =========================================================================================
/**
 * BEGINNER EXPLANATION:
 * Logs every stage of unpaid pre-shift computer boot & workstation setup time (`T0` through `T6`):
 *  - `T0`: Vehicle arrives & shifts into Park inside the user's configured work geofence.
 *  - `T1`: Bolt EV plugs into workplace ChargePoint L2 charger (independent hardware timestamp!).
 *  - `T2`: Driver taps "START DESK SEARCH" on Amazfit Balance 2 watch or in-app simulator.
 *  - `T3`: Driver reaches workstation and taps "CACHED PC" or "NEW PROFILE" as login starts.
 *  - `T4`: Driver taps "TIMEWARP IN" the instant paid payroll clock-in completes.
 *  - `T5`/`T6` (optional): Unpaid re-login after lunch or workstation crash.
 *
 * Notice all site names and wage rates are configurable per-user—no employer names or personal
 * schedules are ever hardcoded into open-source code.
 */
@Entity(tableName = "shift_audit_logs")
data class ShiftAuditLogEntity(
    @PrimaryKey
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "shift_date") val shiftDate: String, // "YYYY-MM-DD"
    @ColumnInfo(name = "geofence_site") val geofenceSite: String = "WORK_SITE_PRIMARY",
    @ColumnInfo(name = "t0_arrived_parked_utc") val t0ArrivedParkedUtc: Long? = null,
    @ColumnInfo(name = "t1_charge_plugged_utc") val t1ChargePluggedUtc: Long? = null,
    @ColumnInfo(name = "charge_session_id") val chargeSessionId: String? = null,
    @ColumnInfo(name = "t2_desk_search_start_utc") val t2DeskSearchStartUtc: Long? = null,
    @ColumnInfo(name = "t3_pc_login_start_utc") val t3PcLoginStartUtc: Long? = null,
    @ColumnInfo(name = "pc_profile_type") val pcProfileType: String? = null, // "CACHED" | "NEW_PROFILE"
    @ColumnInfo(name = "t4_timewarp_paid_utc") val t4TimewarpPaidUtc: Long? = null,
    @ColumnInfo(name = "t5_lunch_or_crash_start_utc") val t5LunchOrCrashStartUtc: Long? = null,
    @ColumnInfo(name = "t6_lunch_or_crash_paid_utc") val t6LunchOrCrashPaidUtc: Long? = null,
    @ColumnInfo(name = "payroll_official_in_utc") val payrollOfficialInUtc: Long? = null,
    @ColumnInfo(name = "desk_prep_seconds") val deskPrepSeconds: Int = 0,
    @ColumnInfo(name = "pc_boot_login_seconds") val pcBootLoginSeconds: Int = 0,
    @ColumnInfo(name = "lunch_relogin_seconds") val lunchReloginSeconds: Int = 0,
    @ColumnInfo(name = "total_unpaid_seconds") val totalUnpaidSeconds: Int = 0,
    @ColumnInfo(name = "is_historical_backfill") val isHistoricalBackfill: Int = 0, // 0 = Live Watch, 1 = Backfill
    @ColumnInfo(name = "applied_hourly_rate") val appliedHourlyRate: Double = 25.00,
    @ColumnInfo(name = "applied_diff_rate") val appliedDiffRate: Double = 2.50,
    @ColumnInfo(name = "flsa_straight_owed_usd") val flsaStraightOwedUsd: Double = 0.0,
    @ColumnInfo(name = "flsa_overtime_1_5x_owed_usd") val flsaOvertime15xOwedUsd: Double = 0.0,
    @ColumnInfo(name = "flsa_liquidated_2x_owed_usd") val flsaLiquidated2xOwedUsd: Double = 0.0,
    @ColumnInfo(name = "notes") val notes: String? = null,
    @ColumnInfo(name = "sync_status") val syncStatus: String = "SYNCED"
)

// =========================================================================================
// 14. GENERIC PRIVATE CUSTODY & OVERNIGHT EVIDENCE VAULT (ROOM V3 — ZERO HARDCODED PII)
// =========================================================================================
/**
 * BEGINNER EXPLANATION:
 * Stores tamper-evident daily parenting / overnight custody records imported from a user's
 * private local JSON calendar or logged manually on-device. Every row carries a deterministic
 * SHA-256 verification hash computed from its fields so records can be audited for integrity.
 *
 * OPEN-SOURCE PRIVACY RULE:
 * All personal names, addresses, case numbers, and anchor dictionaries live strictly inside the
 * user's own private JSON file imported at runtime via Android Storage Access Framework (SAF)—
 * NEVER inside public GitHub source code.
 */
@Entity(tableName = "custody_day_records")
data class CustodyDayRecordEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_iso") val dateIso: String, // "YYYY-MM-DD"
    @ColumnInfo(name = "year") val year: Int,
    @ColumnInfo(name = "month") val month: Int,
    @ColumnInfo(name = "quarter") val quarter: Int,
    @ColumnInfo(name = "overnight_custodian") val overnightCustodian: String, // e.g. "PARENT_A" | "PARENT_B"
    @ColumnInfo(name = "residence_tag") val residenceTag: String,            // e.g. "PRIMARY_HOME" | "ALT_HOME"
    @ColumnInfo(name = "schedule_regime") val scheduleRegime: String,        // e.g. "STANDARD" | "SUMMER" | "WEEKEND" | "HOLIDAY"
    @ColumnInfo(name = "had_school_transport") val hadSchoolTransport: Boolean = false,
    @ColumnInfo(name = "had_therapy_session") val hadTherapySession: Boolean = false,
    @ColumnInfo(name = "therapy_mode") val therapyMode: String? = null,      // e.g. "SOLO" | "ESCORTED"
    @ColumnInfo(name = "had_medical_dental") val hadMedicalDental: Boolean = false,
    @ColumnInfo(name = "had_errand_or_grocery") val hadErrandOrGrocery: Boolean = false,
    @ColumnInfo(name = "had_third_party_handoff") val hadThirdPartyHandoff: Boolean = false,
    @ColumnInfo(name = "had_enrichment_activity") val hadEnrichmentActivity: Boolean = false,
    @ColumnInfo(name = "manual_override") val manualOverride: Boolean = false,
    @ColumnInfo(name = "verification_hash_sha256") val verificationHashSha256: String,
    @ColumnInfo(name = "summary_notes") val summaryNotes: String
)

/**
 * Aggregated empirical timing distribution computed strictly from live watch/simulator shift
 * audits (`isHistoricalBackfill == 0`), plus cumulative unpaid FLSA hours & dollar exposure
 * across all live + reconstructed shifts.
 */
data class EmpiricalTimewarpDistribution(
    val liveSampleCount: Int = 0,
    val medianDeskPrepSec: Int = 0,
    val meanDeskPrepSec: Int = 0,
    val medianCachedBootSec: Int = 0,
    val meanCachedBootSec: Int = 0,
    val medianNewProfileBootSec: Int = 0,
    val meanNewProfileBootSec: Int = 0,
    val totalUnpaidHoursAllShifts: Double = 0.0,
    val totalFlsaStraightOwedUsd: Double = 0.0,
    val totalFlsa15xOvertimeOwedUsd: Double = 0.0,
    val totalFlsa2xLiquidatedOwedUsd: Double = 0.0
)
