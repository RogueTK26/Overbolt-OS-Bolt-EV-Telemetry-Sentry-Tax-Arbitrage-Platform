package com.example.overbolt.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * =========================================================================================
 * OVERBOLT OS — MASTER ROOM SQLITE DATABASE SINGLETON
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * A "Singleton" means there is only ONE open connection to the SQLite database file
 * (`overbolt_os.db`) shared across the entire app. Opening multiple simultaneous database
 * files wastes RAM and risks file-lock crashes.
 *
 * On first launch, `seedReferenceTablesIfEmpty()` inserts strictly factual/configuration
 * reference tables:
 *  - Official IRS Standard Mileage Rates (2022–2026, including 2026 $0.725/mi)
 *  - Your 5 Job Profiles (Primary W-2 Commute, Instacart, DoorDash, Amazon Flex, Personal)
 *  - Starter Time-of-Use (TOU) rate template slots (editable and archivable with effective dates)
 * It does NOT fabricate fake trips or fake charging records—your ledger stays 100% authentic!
 *
 * NON-DESTRUCTIVE MIGRATION GUARANTEE (v2 -> v3):
 * `MIGRATION_2_3` creates the new `shift_audit_logs` and `custody_day_records` tables in place
 * so in-place APK upgrades from GitHub Releases NEVER wipe your live 2021 Bolt EV driving data.
 */
@Database(
    entities = [
        JobEntity::class,
        TripEntity::class,
        RoutePointEntity::class,
        ChargerStationEntity::class,
        UtilityTouRateEntity::class,
        ChargeSessionEntity::class,
        VehicleBaseline23kEntity::class,
        BatteryHealth96CellEntity::class,
        DashCamClipEntity::class,
        OdometerLogEntity::class,
        TaxRuleEntity::class,
        SentryEventEntity::class,
        TrafficStopSessionEntity::class,
        ShiftAuditLogEntity::class,
        CustodyDayRecordEntity::class
    ],
    version = 4,
    exportSchema = false
)
@TypeConverters(OverBoltTypeConverters::class)
abstract class OverBoltDatabase : RoomDatabase() {

    abstract fun dao(): OverBoltDao

    companion object {
        @Volatile
        private var INSTANCE: OverBoltDatabase? = null

        /**
         * Explicit Room migration from schema version 2 -> 3.
         * Adds `shift_audit_logs` (FLSA pre-shift Timewarp/ChargePoint audit) and
         * `custody_day_records` (generic PII-free custody evidence vault) without touching
         * any existing trips, charging sessions, or 23k-mile baseline tables.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shift_audit_logs` (
                        `session_id` TEXT NOT NULL,
                        `shift_date` TEXT NOT NULL,
                        `geofence_site` TEXT NOT NULL,
                        `t0_arrived_parked_utc` INTEGER,
                        `t1_charge_plugged_utc` INTEGER,
                        `charge_session_id` TEXT,
                        `t2_desk_search_start_utc` INTEGER,
                        `t3_pc_login_start_utc` INTEGER,
                        `pc_profile_type` TEXT,
                        `t4_timewarp_paid_utc` INTEGER,
                        `t5_lunch_or_crash_start_utc` INTEGER,
                        `t6_lunch_or_crash_paid_utc` INTEGER,
                        `payroll_official_in_utc` INTEGER,
                        `desk_prep_seconds` INTEGER NOT NULL,
                        `pc_boot_login_seconds` INTEGER NOT NULL,
                        `lunch_relogin_seconds` INTEGER NOT NULL,
                        `total_unpaid_seconds` INTEGER NOT NULL,
                        `is_historical_backfill` INTEGER NOT NULL,
                        `applied_hourly_rate` REAL NOT NULL,
                        `applied_diff_rate` REAL NOT NULL,
                        `flsa_straight_owed_usd` REAL NOT NULL,
                        `flsa_overtime_1_5x_owed_usd` REAL NOT NULL,
                        `flsa_liquidated_2x_owed_usd` REAL NOT NULL,
                        `notes` TEXT,
                        `sync_status` TEXT NOT NULL,
                        PRIMARY KEY(`session_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custody_day_records` (
                        `date_iso` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `quarter` INTEGER NOT NULL,
                        `overnight_custodian` TEXT NOT NULL,
                        `residence_tag` TEXT NOT NULL,
                        `schedule_regime` TEXT NOT NULL,
                        `had_school_transport` INTEGER NOT NULL,
                        `had_therapy_session` INTEGER NOT NULL,
                        `therapy_mode` TEXT,
                        `had_medical_dental` INTEGER NOT NULL,
                        `had_errand_or_grocery` INTEGER NOT NULL,
                        `had_third_party_handoff` INTEGER NOT NULL,
                        `had_enrichment_activity` INTEGER NOT NULL,
                        `manual_override` INTEGER NOT NULL,
                        `verification_hash_sha256` TEXT NOT NULL,
                        `summary_notes` TEXT NOT NULL,
                        PRIMARY KEY(`date_iso`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Explicit lossless Room migration from schema version 3 -> 4 (Absorbed MileAudit Pro fields).
         * Adds `gracePeriodMinutes`, `ocrMatchBufferMinutes`, and `homeOfficeQualified` to `trips`,
         * adds the missing 2022 H1 IRS rate ($0.585), and updates the 2026 medical rate to $0.205/mi
         * without disturbing any stored user data.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `gracePeriodMinutes` INTEGER NOT NULL DEFAULT 5")
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `ocrMatchBufferMinutes` INTEGER NOT NULL DEFAULT 45")
                db.execSQL("ALTER TABLE `trips` ADD COLUMN `homeOfficeQualified` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `tax_rules` SET `medicalMovingRatePerMile` = 0.205 " +
                        "WHERE `taxYear` = 2026 AND ABS(`medicalMovingRatePerMile` - 0.21) < 0.001"
                )
                db.execSQL(
                    """
                    INSERT INTO `tax_rules` (`taxYear`, `effectiveStartDate`, `effectiveEndDate`, `businessRatePerMile`, `medicalMovingRatePerMile`, `charityRatePerMile`)
                    SELECT 2022, '2022-01-01', '2022-06-30', 0.585, 0.18, 0.14
                    WHERE NOT EXISTS (
                        SELECT 1 FROM `tax_rules` WHERE `taxYear` = 2022 AND `effectiveStartDate` = '2022-01-01'
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): OverBoltDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OverBoltDatabase::class.java,
                    "overbolt_os.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        /**
         * Seeds factual IRS statutory mileage rates (2022–2026), your 5 Job profiles, and
         * starter TOU schedule rules on first launch without inserting fake trips.
         */
        suspend fun seedReferenceTablesIfEmpty(database: OverBoltDatabase) = withContext(Dispatchers.IO) {
            val dao = database.dao()

            if (dao.getAllJobsOnce().isEmpty()) {
                dao.insertJobs(
                    listOf(
                        JobEntity(
                            name = "Primary W-2 Commute",
                            defaultClassification = TripClassification.COMMUTE,
                            defaultPurposeTemplate = "Daily commute to W-2 workplace (Free ChargePoint access)",
                            isTaxDeductible = false
                        ),
                        JobEntity(
                            name = "Instacart",
                            defaultClassification = TripClassification.BUSINESS,
                            defaultPurposeTemplate = "Instacart grocery shopping & delivery batch",
                            isTaxDeductible = true
                        ),
                        JobEntity(
                            name = "DoorDash",
                            defaultClassification = TripClassification.BUSINESS,
                            defaultPurposeTemplate = "DoorDash merchant pickup & customer delivery",
                            isTaxDeductible = true
                        ),
                        JobEntity(
                            name = "Amazon Flex",
                            defaultClassification = TripClassification.BUSINESS,
                            defaultPurposeTemplate = "Amazon Flex logistics block route",
                            isTaxDeductible = true
                        ),
                        JobEntity(
                            name = "Personal",
                            defaultClassification = TripClassification.PERSONAL,
                            defaultPurposeTemplate = "Personal errand / leisure drive",
                            isTaxDeductible = false
                        )
                    )
                )
            }

            if (dao.getAllTaxRulesOnce().isEmpty()) {
                dao.insertTaxRules(
                    listOf(
                        // Official IRS Standard Mileage Rates (2022 H1/H2 split–2026)
                        TaxRuleEntity(
                            taxYear = 2026,
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "2026-12-31",
                            businessRatePerMile = 0.725,
                            medicalMovingRatePerMile = 0.205,
                            charityRatePerMile = 0.14
                        ),
                        TaxRuleEntity(
                            taxYear = 2025,
                            effectiveStartDate = "2025-01-01",
                            effectiveEndDate = "2025-12-31",
                            businessRatePerMile = 0.70,
                            medicalMovingRatePerMile = 0.21,
                            charityRatePerMile = 0.14
                        ),
                        TaxRuleEntity(
                            taxYear = 2024,
                            effectiveStartDate = "2024-01-01",
                            effectiveEndDate = "2024-12-31",
                            businessRatePerMile = 0.67,
                            medicalMovingRatePerMile = 0.21,
                            charityRatePerMile = 0.14
                        ),
                        TaxRuleEntity(
                            taxYear = 2023,
                            effectiveStartDate = "2023-01-01",
                            effectiveEndDate = "2023-12-31",
                            businessRatePerMile = 0.655,
                            medicalMovingRatePerMile = 0.22,
                            charityRatePerMile = 0.14
                        ),
                        TaxRuleEntity(
                            taxYear = 2022,
                            effectiveStartDate = "2022-07-01",
                            effectiveEndDate = "2022-12-31",
                            businessRatePerMile = 0.625,
                            medicalMovingRatePerMile = 0.22,
                            charityRatePerMile = 0.14
                        ),
                        TaxRuleEntity(
                            taxYear = 2022,
                            effectiveStartDate = "2022-01-01",
                            effectiveEndDate = "2022-06-30",
                            businessRatePerMile = 0.585,
                            medicalMovingRatePerMile = 0.18,
                            charityRatePerMile = 0.14
                        )
                    )
                )
            }

            if (dao.getAllTouRatesOnce().isEmpty()) {
                // Editable baseline TOU plan template (Super Off-Peak overnight, Off-Peak day, On-Peak evening)
                dao.insertTouRates(
                    listOf(
                        UtilityTouRateEntity(
                            utilityProviderName = "Home Utility (Edit Rate)",
                            ratePlanName = "EV-TOU Overnight",
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "9999-12-31",
                            periodType = TouPeriodType.SUPER_OFF_PEAK,
                            isWeekendRate = false,
                            startHour24 = 0,
                            endHour24 = 6,
                            ratePerKwhUsd = 0.12
                        ),
                        UtilityTouRateEntity(
                            utilityProviderName = "Home Utility (Edit Rate)",
                            ratePlanName = "EV-TOU Overnight",
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "9999-12-31",
                            periodType = TouPeriodType.OFF_PEAK,
                            isWeekendRate = false,
                            startHour24 = 6,
                            endHour24 = 16,
                            ratePerKwhUsd = 0.18
                        ),
                        UtilityTouRateEntity(
                            utilityProviderName = "Home Utility (Edit Rate)",
                            ratePlanName = "EV-TOU Overnight",
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "9999-12-31",
                            periodType = TouPeriodType.ON_PEAK,
                            isWeekendRate = false,
                            startHour24 = 16,
                            endHour24 = 21,
                            ratePerKwhUsd = 0.34
                        ),
                        UtilityTouRateEntity(
                            utilityProviderName = "Home Utility (Edit Rate)",
                            ratePlanName = "EV-TOU Overnight",
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "9999-12-31",
                            periodType = TouPeriodType.OFF_PEAK,
                            isWeekendRate = false,
                            startHour24 = 21,
                            endHour24 = 24,
                            ratePerKwhUsd = 0.18
                        ),
                        UtilityTouRateEntity(
                            utilityProviderName = "Home Utility (Edit Rate)",
                            ratePlanName = "EV-TOU Overnight",
                            effectiveStartDate = "2026-01-01",
                            effectiveEndDate = "9999-12-31",
                            periodType = TouPeriodType.SUPER_OFF_PEAK,
                            isWeekendRate = true,
                            startHour24 = 0,
                            endHour24 = 16,
                            ratePerKwhUsd = 0.12
                        )
                    )
                )
            }
        }
    }
}
