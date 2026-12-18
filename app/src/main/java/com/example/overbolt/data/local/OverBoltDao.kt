package com.example.overbolt.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * =========================================================================================
 * OVERBOLT OS — ROOM DATA ACCESS OBJECT (DAO)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF A DAO:
 * A DAO is a menu of database operations. Instead of writing raw SQLite boilerplate everywhere,
 * we write clean Kotlin function signatures with `@Query` or `@Insert`.
 *
 * - Functions returning `Flow<List<...>>` are REACTIVE: whenever a new trip or charging session
 *   is saved, Jetpack Compose automatically refreshes the screen without manual reload buttons!
 * - Functions marked `suspend` run asynchronously on a background thread using Kotlin Coroutines
 *   so the UI stays buttery smooth at 120Hz on your OnePlus 13.
 */
@Dao
interface OverBoltDao {

    // -------------------------------------------------------------------------------------
    // 1. JOB PROFILES
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM jobs WHERE isActive = 1 ORDER BY id ASC")
    fun observeActiveJobs(): Flow<List<JobEntity>>

    @Query("SELECT * FROM jobs ORDER BY id ASC")
    suspend fun getAllJobsOnce(): List<JobEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobs(jobs: List<JobEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJob(job: JobEntity): Long

    // -------------------------------------------------------------------------------------
    // 2. MASTER TRIPS & 1Hz TELEMETRY BREADCRUMBS
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM trips ORDER BY startTimeEpochMs DESC")
    fun observeAllTrips(): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips WHERE taxYear = :year ORDER BY startTimeEpochMs DESC")
    fun observeTripsByTaxYear(year: Int): Flow<List<TripEntity>>

    @Query("SELECT * FROM trips ORDER BY startTimeEpochMs DESC")
    suspend fun getAllTripsOnce(): List<TripEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrips(trips: List<TripEntity>)

    @Update
    suspend fun updateTrip(trip: TripEntity)

    @Delete
    suspend fun deleteTrip(trip: TripEntity)

    @Query("SELECT * FROM route_points WHERE tripId = :tripId ORDER BY timestampEpochMs ASC")
    suspend fun getRoutePointsForTrip(tripId: Long): List<RoutePointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutePoints(points: List<RoutePointEntity>)

    // -------------------------------------------------------------------------------------
    // 3. VISITED EV CHARGER STATION DIRECTORY
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM charger_stations ORDER BY lastVisitedEpochMs DESC")
    fun observeChargerStations(): Flow<List<ChargerStationEntity>>

    @Query("SELECT * FROM charger_stations ORDER BY stationName ASC")
    suspend fun getChargerStationsOnce(): List<ChargerStationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChargerStation(station: ChargerStationEntity): Long

    @Delete
    suspend fun deleteChargerStation(station: ChargerStationEntity)

    // -------------------------------------------------------------------------------------
    // 4. UTILITY TIME-OF-USE (TOU) HISTORICAL RATE ARCHIVE
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM utility_tou_rates ORDER BY effectiveStartDate DESC, startHour24 ASC")
    fun observeTouRates(): Flow<List<UtilityTouRateEntity>>

    @Query("SELECT * FROM utility_tou_rates WHERE effectiveStartDate <= :isoDate AND effectiveEndDate >= :isoDate")
    suspend fun getTouRatesForDate(isoDate: String): List<UtilityTouRateEntity>

    @Query("SELECT * FROM utility_tou_rates")
    suspend fun getAllTouRatesOnce(): List<UtilityTouRateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTouRate(rate: UtilityTouRateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTouRates(rates: List<UtilityTouRateEntity>)

    @Delete
    suspend fun deleteTouRate(rate: UtilityTouRateEntity)

    // -------------------------------------------------------------------------------------
    // 5. CHARGING SESSIONS & FIFO BATTERY ENERGY LEDGER
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM charge_sessions ORDER BY startTimeEpochMs DESC")
    fun observeChargeSessions(): Flow<List<ChargeSessionEntity>>

    @Query("SELECT * FROM charge_sessions ORDER BY startTimeEpochMs DESC LIMIT 1")
    suspend fun getLatestChargeSession(): ChargeSessionEntity?

    @Query("SELECT * FROM charge_sessions ORDER BY startTimeEpochMs DESC")
    suspend fun getAllChargeSessionsOnce(): List<ChargeSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChargeSession(session: ChargeSessionEntity): Long

    @Delete
    suspend fun deleteChargeSession(session: ChargeSessionEntity)

    // -------------------------------------------------------------------------------------
    // 6. 23,000-MILE UNTOUCHED TRIP METER & BECM LIFETIME BASELINE VAULT
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM vehicle_baseline_vault WHERE id = 1")
    fun observeVehicleBaseline(): Flow<VehicleBaseline23kEntity?>

    @Query("SELECT * FROM vehicle_baseline_vault WHERE id = 1")
    suspend fun getVehicleBaselineOnce(): VehicleBaseline23kEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVehicleBaseline(baseline: VehicleBaseline23kEntity)

    // -------------------------------------------------------------------------------------
    // 7. 96-CELL BATTERY HEALTH & 12V AUXILIARY LOGS
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM battery_health_logs ORDER BY timestampEpochMs DESC")
    fun observeBatteryHealthLogs(): Flow<List<BatteryHealth96CellEntity>>

    @Query("SELECT * FROM battery_health_logs ORDER BY timestampEpochMs DESC")
    suspend fun getAllBatteryHealthLogsOnce(): List<BatteryHealth96CellEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBatteryHealthLog(log: BatteryHealth96CellEntity): Long

    // -------------------------------------------------------------------------------------
    // 8. IIWEY N5 4-CHANNEL DASH CAM CLIPS
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM dash_cam_clips ORDER BY timestampEpochMs DESC")
    fun observeDashCamClips(): Flow<List<DashCamClipEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDashCamClip(clip: DashCamClipEntity): Long

    @Delete
    suspend fun deleteDashCamClip(clip: DashCamClipEntity)

    // -------------------------------------------------------------------------------------
    // 9. IRS ODOMETER LOGS & STATUTORY TAX RULES
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM odometer_logs ORDER BY readingDate DESC")
    fun observeOdometerLogs(): Flow<List<OdometerLogEntity>>

    @Query("SELECT * FROM odometer_logs ORDER BY readingDate DESC")
    suspend fun getAllOdometerLogsOnce(): List<OdometerLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOdometerLog(log: OdometerLogEntity): Long

    @Query("SELECT * FROM trips WHERE taxYear = :year ORDER BY startTimeEpochMs DESC")
    suspend fun getTripsByTaxYearOnce(year: Int): List<TripEntity>

    @Query("SELECT * FROM tax_rules ORDER BY taxYear DESC, effectiveStartDate DESC")
    fun observeTaxRules(): Flow<List<TaxRuleEntity>>

    @Query("SELECT * FROM tax_rules WHERE taxYear = :year ORDER BY effectiveStartDate DESC LIMIT 1")
    suspend fun getTaxRuleForYear(year: Int): TaxRuleEntity?

    @Query("SELECT * FROM tax_rules WHERE effectiveStartDate <= :isoDate AND effectiveEndDate >= :isoDate ORDER BY effectiveStartDate DESC LIMIT 1")
    suspend fun getTaxRuleForDate(isoDate: String): TaxRuleEntity?

    @Query("SELECT * FROM tax_rules")
    suspend fun getAllTaxRulesOnce(): List<TaxRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTaxRules(rules: List<TaxRuleEntity>)

    @Query("DELETE FROM tax_rules WHERE taxYear = :year")
    suspend fun deleteTaxRulesForYear(year: Int)

    @Query("DELETE FROM tax_rules WHERE taxYear = :year AND effectiveStartDate = :startDate AND effectiveEndDate = :endDate")
    suspend fun deleteTaxRuleWindow(year: Int, startDate: String, endDate: String)

    @Delete
    suspend fun deleteTaxRule(rule: TaxRuleEntity)

    // -------------------------------------------------------------------------------------
    // 10. ADAPTIVE SENTRY EVENTS & WI-FI OUTBOX
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM sentry_events ORDER BY timestampEpochMs DESC LIMIT 200")
    fun observeSentryEvents(): Flow<List<SentryEventEntity>>

    @Query("SELECT * FROM sentry_events WHERE deliveryStatus IN ('QUEUED_WIFI', 'FAILED_RETRY') ORDER BY timestampEpochMs ASC")
    suspend fun getPendingOutboxSentryEvents(): List<SentryEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSentryEvent(event: SentryEventEntity): Long

    @Update
    suspend fun updateSentryEvent(event: SentryEventEntity)

    @Delete
    suspend fun deleteSentryEvent(event: SentryEventEntity)

    @Query("DELETE FROM sentry_events WHERE deliveryStatus IN ('SENT_WIFI', 'SENT_CELLULAR')")
    suspend fun clearDeliveredSentryEvents()

    // -------------------------------------------------------------------------------------
    // 11. POLICE TRAFFIC STOP & PRACTICE DRILL SESSIONS
    // -------------------------------------------------------------------------------------
    @Query("SELECT * FROM traffic_stop_sessions ORDER BY startedAtMs DESC LIMIT 100")
    fun observeTrafficStopSessions(): Flow<List<TrafficStopSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrafficStopSession(session: TrafficStopSessionEntity): Long

    @Update
    suspend fun updateTrafficStopSession(session: TrafficStopSessionEntity)

    @Delete
    suspend fun deleteTrafficStopSession(session: TrafficStopSessionEntity)

    // -------------------------------------------------------------------------------------
    // 12. PRE-SHIFT TIMEWARP & CHARGEPOINT FLSA WAGE AUDIT LOGS (ROOM V3)
    // -------------------------------------------------------------------------------------
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShiftAudit(log: ShiftAuditLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShiftAudits(logs: List<ShiftAuditLogEntity>)

    @Query("SELECT * FROM shift_audit_logs ORDER BY shift_date DESC, t2_desk_search_start_utc DESC")
    fun observeAllShiftAudits(): Flow<List<ShiftAuditLogEntity>>

    @Query("SELECT * FROM shift_audit_logs ORDER BY shift_date ASC")
    suspend fun getAllShiftAuditsOnce(): List<ShiftAuditLogEntity>

    @Delete
    suspend fun deleteShiftAudit(log: ShiftAuditLogEntity)

    // -------------------------------------------------------------------------------------
    // 13. GENERIC PRIVATE CUSTODY & OVERNIGHT EVIDENCE VAULT (ROOM V3, ZERO HARDCODED PII)
    // -------------------------------------------------------------------------------------
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustodyDay(record: CustodyDayRecordEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustodyDays(records: List<CustodyDayRecordEntity>)

    @Query("SELECT * FROM custody_day_records ORDER BY date_iso DESC")
    fun observeAllCustodyDays(): Flow<List<CustodyDayRecordEntity>>

    @Query("SELECT * FROM custody_day_records ORDER BY date_iso ASC")
    suspend fun getAllCustodyDaysOnce(): List<CustodyDayRecordEntity>

    @Query("SELECT COUNT(*) FROM custody_day_records WHERE year = :year AND overnight_custodian = :custodianTag")
    suspend fun getOvernightsForYearByCustodian(year: Int, custodianTag: String): Int

    @Delete
    suspend fun deleteCustodyDay(record: CustodyDayRecordEntity)
}
