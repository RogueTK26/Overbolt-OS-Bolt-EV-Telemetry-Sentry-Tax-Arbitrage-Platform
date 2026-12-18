package com.example.overbolt.data.repository

import com.example.overbolt.data.local.*
import com.example.overbolt.data.prefs.OverBoltPreferences
import com.example.overbolt.data.prefs.OverBoltSettings
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — REPOSITORY LAYER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * In Android MVVM architecture, the UI and ViewModel never talk directly to SQLite.
 * Instead, they talk to a Repository. This keeps all database + DataStore coordination
 * clean, testable, and easy to swap or back up later.
 */
class OverBoltRepository(
    private val dao: OverBoltDao,
    private val preferences: OverBoltPreferences
) {
    val activeJobs: Flow<List<JobEntity>> = dao.observeActiveJobs()
    val allTrips: Flow<List<TripEntity>> = dao.observeAllTrips()
    val chargerStations: Flow<List<ChargerStationEntity>> = dao.observeChargerStations()
    val touRates: Flow<List<UtilityTouRateEntity>> = dao.observeTouRates()
    val chargeSessions: Flow<List<ChargeSessionEntity>> = dao.observeChargeSessions()
    val vehicleBaseline: Flow<VehicleBaseline23kEntity?> = dao.observeVehicleBaseline()
    val batteryHealthLogs: Flow<List<BatteryHealth96CellEntity>> = dao.observeBatteryHealthLogs()
    val dashCamClips: Flow<List<DashCamClipEntity>> = dao.observeDashCamClips()
    val odometerLogs: Flow<List<OdometerLogEntity>> = dao.observeOdometerLogs()
    val taxRules: Flow<List<TaxRuleEntity>> = dao.observeTaxRules()
    val sentryEvents: Flow<List<SentryEventEntity>> = dao.observeSentryEvents()
    val trafficStopSessions: Flow<List<TrafficStopSessionEntity>> = dao.observeTrafficStopSessions()
    val shiftAuditLogs: Flow<List<ShiftAuditLogEntity>> = dao.observeAllShiftAudits()
    val custodyDayRecords: Flow<List<CustodyDayRecordEntity>> = dao.observeAllCustodyDays()
    val settings: Flow<OverBoltSettings> = preferences.settingsFlow

    suspend fun upsertShiftAudit(log: ShiftAuditLogEntity) = dao.upsertShiftAudit(log)
    suspend fun upsertShiftAudits(logs: List<ShiftAuditLogEntity>) = dao.upsertShiftAudits(logs)
    suspend fun getAllShiftAuditsOnce(): List<ShiftAuditLogEntity> = dao.getAllShiftAuditsOnce()
    suspend fun deleteShiftAudit(log: ShiftAuditLogEntity) = dao.deleteShiftAudit(log)

    suspend fun upsertCustodyDay(record: CustodyDayRecordEntity) = dao.upsertCustodyDay(record)
    suspend fun upsertCustodyDays(records: List<CustodyDayRecordEntity>) = dao.upsertCustodyDays(records)
    suspend fun getAllCustodyDaysOnce(): List<CustodyDayRecordEntity> = dao.getAllCustodyDaysOnce()
    suspend fun getOvernightsForYearByCustodian(year: Int, custodianTag: String): Int =
        dao.getOvernightsForYearByCustodian(year, custodianTag)
    suspend fun deleteCustodyDay(record: CustodyDayRecordEntity) = dao.deleteCustodyDay(record)

    suspend fun saveSentryEvent(event: SentryEventEntity): Long = dao.insertSentryEvent(event)
    suspend fun updateSentryEvent(event: SentryEventEntity) = dao.updateSentryEvent(event)
    suspend fun deleteSentryEvent(event: SentryEventEntity) = dao.deleteSentryEvent(event)
    suspend fun getPendingOutboxSentryEvents(): List<SentryEventEntity> = dao.getPendingOutboxSentryEvents()
    suspend fun clearDeliveredSentryEvents() = dao.clearDeliveredSentryEvents()

    suspend fun saveTrafficStopSession(session: TrafficStopSessionEntity): Long = dao.insertTrafficStopSession(session)
    suspend fun updateTrafficStopSession(session: TrafficStopSessionEntity) = dao.updateTrafficStopSession(session)
    suspend fun deleteTrafficStopSession(session: TrafficStopSessionEntity) = dao.deleteTrafficStopSession(session)

    suspend fun saveTrip(trip: TripEntity, routePoints: List<RoutePointEntity> = emptyList()): Long {
        val tripId = dao.insertTrip(trip)
        if (routePoints.isNotEmpty()) {
            dao.insertRoutePoints(routePoints.map { it.copy(tripId = tripId) })
        }
        return tripId
    }

    suspend fun saveTripsBulk(trips: List<TripEntity>) = dao.insertTrips(trips)

    suspend fun updateTrip(trip: TripEntity) = dao.updateTrip(trip)

    suspend fun deleteTrip(trip: TripEntity) = dao.deleteTrip(trip)

    suspend fun getRoutePoints(tripId: Long): List<RoutePointEntity> = dao.getRoutePointsForTrip(tripId)

    suspend fun saveChargerStation(station: ChargerStationEntity): Long = dao.insertChargerStation(station)

    suspend fun deleteChargerStation(station: ChargerStationEntity) = dao.deleteChargerStation(station)

    suspend fun saveTouRate(rate: UtilityTouRateEntity): Long = dao.insertTouRate(rate)

    suspend fun deleteTouRate(rate: UtilityTouRateEntity) = dao.deleteTouRate(rate)

    suspend fun getTouRatesForDate(isoDate: String): List<UtilityTouRateEntity> = dao.getTouRatesForDate(isoDate)

    suspend fun saveChargeSession(session: ChargeSessionEntity): Long = dao.insertChargeSession(session)

    suspend fun deleteChargeSession(session: ChargeSessionEntity) = dao.deleteChargeSession(session)

    suspend fun saveVehicleBaseline(baseline: VehicleBaseline23kEntity) = dao.upsertVehicleBaseline(baseline)

    suspend fun saveBatteryHealthLog(log: BatteryHealth96CellEntity): Long = dao.insertBatteryHealthLog(log)

    suspend fun saveDashCamClip(clip: DashCamClipEntity): Long = dao.insertDashCamClip(clip)

    suspend fun deleteDashCamClip(clip: DashCamClipEntity) = dao.deleteDashCamClip(clip)

    suspend fun saveOdometerLog(log: OdometerLogEntity): Long = dao.insertOdometerLog(log)

    suspend fun getTaxRateForYear(year: Int): Double {
        return dao.getTaxRuleForYear(year)?.businessRatePerMile ?: 0.725
    }

    suspend fun getTaxRuleForDate(epochMs: Long, taxYearFallback: Int): TaxRuleEntity? {
        val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(epochMs))
        return dao.getTaxRuleForDate(isoDate) ?: dao.getTaxRuleForYear(taxYearFallback)
    }

    suspend fun getApplicableIrsRate(
        classification: TripClassification,
        tripStartEpochMs: Long,
        taxYearFallback: Int
    ): Double {
        val rule = getTaxRuleForDate(tripStartEpochMs, taxYearFallback)
        return when (classification) {
            TripClassification.BUSINESS -> rule?.businessRatePerMile ?: 0.725
            TripClassification.MEDICAL -> rule?.medicalMovingRatePerMile ?: 0.205
            TripClassification.CHARITY -> rule?.charityRatePerMile ?: 0.14
            TripClassification.COMMUTE, TripClassification.PERSONAL -> 0.0
        }
    }

    /**
     * Replaces the IRS mileage rule for [rule.taxYear] (or specific split-year effective window)
     * and optionally recalculates all stored BUSINESS, MEDICAL, and CHARITY trips in that range.
     */
    suspend fun upsertTaxRuleForYear(rule: TaxRuleEntity, recalculateExistingTrips: Boolean = true): Int {
        val isFullYear = rule.effectiveStartDate == "${rule.taxYear}-01-01" &&
            rule.effectiveEndDate == "${rule.taxYear}-12-31"
        if (isFullYear) {
            dao.deleteTaxRulesForYear(rule.taxYear)
        } else {
            dao.deleteTaxRuleWindow(rule.taxYear, rule.effectiveStartDate, rule.effectiveEndDate)
        }
        dao.insertTaxRules(listOf(rule.copy(id = 0)))
        if (!recalculateExistingTrips) return 0

        val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val yearTrips = dao.getTripsByTaxYearOnce(rule.taxYear)
        var updatedCount = 0
        for (trip in yearTrips) {
            val tripDate = isoFmt.format(Date(trip.startTimeEpochMs))
            if (tripDate < rule.effectiveStartDate || tripDate > rule.effectiveEndDate) continue

            val applicableRate = when (trip.classification) {
                TripClassification.BUSINESS -> rule.businessRatePerMile
                TripClassification.MEDICAL -> rule.medicalMovingRatePerMile
                TripClassification.CHARITY -> rule.charityRatePerMile
                TripClassification.COMMUTE, TripClassification.PERSONAL -> null
            }
            if (applicableRate != null) {
                val miles = trip.verifiedDistanceMiles ?: trip.rawDistanceMiles
                val newIrs = miles * applicableRate
                val newArb = newIrs - trip.paidElectricityCostUsd
                dao.updateTrip(
                    trip.copy(
                        irsDeductionValueUsd = newIrs,
                        netEvTaxArbitrageProfitUsd = newArb
                    )
                )
                updatedCount++
            }
        }
        return updatedCount
    }

    suspend fun deleteTaxRule(rule: TaxRuleEntity) = dao.deleteTaxRule(rule)

    suspend fun updateSettings(transform: (OverBoltSettings) -> OverBoltSettings) {
        preferences.updateSettings(transform)
    }

    suspend fun getFullBackupSnapshot(): OverBoltBackupSnapshot {
        return OverBoltBackupSnapshot(
            trips = dao.getAllTripsOnce(),
            chargeSessions = dao.getAllChargeSessionsOnce(),
            chargerStations = dao.getChargerStationsOnce(),
            touRates = dao.getAllTouRatesOnce(),
            batteryLogs = dao.getAllBatteryHealthLogsOnce(),
            odometerLogs = dao.getAllOdometerLogsOnce(),
            taxRules = dao.getAllTaxRulesOnce(),
            baseline = dao.getVehicleBaselineOnce(),
            shiftAudits = dao.getAllShiftAuditsOnce(),
            custodyDays = dao.getAllCustodyDaysOnce()
        )
    }
}

data class OverBoltBackupSnapshot(
    val trips: List<TripEntity>,
    val chargeSessions: List<ChargeSessionEntity>,
    val chargerStations: List<ChargerStationEntity>,
    val touRates: List<UtilityTouRateEntity>,
    val batteryLogs: List<BatteryHealth96CellEntity>,
    val odometerLogs: List<OdometerLogEntity>,
    val taxRules: List<TaxRuleEntity>,
    val baseline: VehicleBaseline23kEntity?,
    val shiftAudits: List<ShiftAuditLogEntity> = emptyList(),
    val custodyDays: List<CustodyDayRecordEntity> = emptyList()
)
