package com.example.overbolt.domain

import com.example.overbolt.data.local.ChargeSessionEntity
import com.example.overbolt.data.local.CustodyDayRecordEntity
import com.example.overbolt.data.local.EmpiricalTimewarpDistribution
import com.example.overbolt.data.local.ShiftAuditLogEntity
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * =========================================================================================
 * OVERBOLT OS — PRE-SHIFT FLSA TIMEWARP & PRIVATE CUSTODY EVIDENCE ENGINE (100% PII-FREE)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * This domain engine handles two high-integrity offline legal/financial audit workflows:
 *
 * 1. FLSA PRE-SHIFT WAGE AUDIT (29 U.S.C. § 216(b)):
 *    - Takes raw millisecond timestamps (`T0` arrival, `T1` ChargePoint plug-in, `T2` desk
 *      search start, `T3` PC login start with `CACHED` vs `NEW_PROFILE`, `T4` Timewarp paid
 *      clock-in, and optional `T5`–`T6` lunch/crash re-login).
 *    - Computes straight-time wages, 1.5x overtime exposure, and 2x FLSA liquidated damages
 *      using the hourly base rate and shift differential configured by the user in Settings.
 *    - Computes separate empirical MEDIAN and MEAN boot-time distributions from live watch
 *      sessions (`isHistoricalBackfill == 0`) so historical shifts can be reconstructed
 *      conservatively from independent ChargePoint L2 plug-in timestamps.
 *
 * 2. GENERIC MULTI-ANCHOR CUSTODY & OVERNIGHT EVIDENCE VAULT:
 *    - Zero personal names, addresses, case numbers, or schedules exist in this source file.
 *    - Users import their own private custody calendar / anchor JSON file locally on their
 *      device via Android Storage Access Framework (SAF), or log manual day entries.
 *    - Every record is stamped with a deterministic SHA-256 verification digest and rolled
 *      up into annual and quarterly overnight & care-event summaries.
 */
object CustodyAndTimewarpBackfillEngine {

    /**
     * Aggregated annual summary for the Private Custody & Overnight Evidence Vault.
     */
    data class CustodyYearSummary(
        val year: Int,
        val totalDaysLogged: Int,
        val parentAOvernights: Int,
        val parentBOvernights: Int,
        val parentAPercent: Double,
        val schoolTransportDays: Int,
        val therapyDays: Int,
        val medicalDentalDays: Int,
        val enrichmentDays: Int,
        val verifiedHashCount: Int,
        val quarterlyBreakdown: Map<Int, Pair<Int, Int>> // quarter (1..4) -> (parentA, parentB)
    )

    // =====================================================================================
    // 1. FLSA WAGE AUDIT & EMPIRICAL BOOT-TIME DISTRIBUTION ENGINE
    // =====================================================================================

    /**
     * Enriches a raw [ShiftAuditLogEntity] with unpaid duration totals and FLSA dollar
     * calculations using the user's configured [baseHourlyRate] and [shiftDiffRate].
     *
     * Formula breakdown:
     *  - `totalUnpaidSeconds = deskPrepSeconds + pcBootLoginSeconds + lunchReloginSeconds`
     *  - `hours = totalUnpaidSeconds / 3600.0`
     *  - `effectiveRate = baseHourlyRate + shiftDiffRate`
     *  - `straightUsd = hours * effectiveRate`
     *  - `overtime15xUsd = straightUsd * 1.5`
     *  - `liquidated2xUsd = overtime15xUsd * 2.0` (FLSA 29 U.S.C. § 216(b) statutory doubling)
     */
    fun enrichShiftWithFlsaMath(
        raw: ShiftAuditLogEntity,
        baseHourlyRate: Double = raw.appliedHourlyRate,
        shiftDiffRate: Double = raw.appliedDiffRate
    ): ShiftAuditLogEntity {
        val safeBase = baseHourlyRate.coerceAtLeast(0.0)
        val safeDiff = shiftDiffRate.coerceAtLeast(0.0)

        val computedDesk = if (raw.deskPrepSeconds > 0) {
            raw.deskPrepSeconds
        } else if (raw.t2DeskSearchStartUtc != null && raw.t3PcLoginStartUtc != null) {
            ((raw.t3PcLoginStartUtc - raw.t2DeskSearchStartUtc) / 1000L).toInt().coerceAtLeast(0)
        } else 0

        val computedBoot = if (raw.pcBootLoginSeconds > 0) {
            raw.pcBootLoginSeconds
        } else if (raw.t3PcLoginStartUtc != null && raw.t4TimewarpPaidUtc != null) {
            ((raw.t4TimewarpPaidUtc - raw.t3PcLoginStartUtc) / 1000L).toInt().coerceAtLeast(0)
        } else 0

        val computedLunch = if (raw.lunchReloginSeconds > 0) {
            raw.lunchReloginSeconds
        } else if (raw.t5LunchOrCrashStartUtc != null && raw.t6LunchOrCrashPaidUtc != null) {
            ((raw.t6LunchOrCrashPaidUtc - raw.t5LunchOrCrashStartUtc) / 1000L).toInt().coerceAtLeast(0)
        } else 0

        val totalUnpaidSec = if (raw.totalUnpaidSeconds > 0) {
            raw.totalUnpaidSeconds
        } else {
            computedDesk + computedBoot + computedLunch
        }

        val hours = totalUnpaidSec / 3600.0
        val effectiveRate = safeBase + safeDiff
        val straightUsd = round2(hours * effectiveRate)
        val ot15xUsd = round2(hours * effectiveRate * 1.5)
        val liquidated2xUsd = round2(ot15xUsd * 2.0)

        return raw.copy(
            deskPrepSeconds = computedDesk,
            pcBootLoginSeconds = computedBoot,
            lunchReloginSeconds = computedLunch,
            totalUnpaidSeconds = totalUnpaidSec,
            appliedHourlyRate = safeBase,
            appliedDiffRate = safeDiff,
            flsaStraightOwedUsd = straightUsd,
            flsaOvertime15xOwedUsd = ot15xUsd,
            flsaLiquidated2xOwedUsd = liquidated2xUsd
        )
    }

    /**
     * Computes separate empirical MEDIAN and MEAN distributions strictly from LIVE shift logs
     * (`isHistoricalBackfill == 0`), plus cumulative unpaid hours and FLSA dollar totals across
     * all live + historically reconstructed shifts.
     *
     * Why separate CACHED vs NEW_PROFILE?
     * Hot-desking environments have bimodal login times: a cached workstation profile logs in
     * much faster than a brand-new profile rebuild. Separating the two prevents skewing the
     * median during audits or historical reconstructions.
     */
    fun computeEmpiricalDistributions(logs: List<ShiftAuditLogEntity>): EmpiricalTimewarpDistribution {
        val live = logs.filter { it.isHistoricalBackfill == 0 && it.totalUnpaidSeconds > 0 }
        val deskList = live.map { it.deskPrepSeconds }.filter { it > 0 }.sorted()
        val cachedList = live
            .filter { it.pcProfileType.equals("CACHED", ignoreCase = true) }
            .map { it.pcBootLoginSeconds }
            .filter { it > 0 }
            .sorted()
        val newProfileList = live
            .filter { it.pcProfileType.equals("NEW_PROFILE", ignoreCase = true) }
            .map { it.pcBootLoginSeconds }
            .filter { it > 0 }
            .sorted()

        val totalSecondsAll = logs.sumOf { it.totalUnpaidSeconds }
        val totalStraight = logs.sumOf { it.flsaStraightOwedUsd }
        val totalOt15x = logs.sumOf { it.flsaOvertime15xOwedUsd }
        val totalLiq2x = logs.sumOf { it.flsaLiquidated2xOwedUsd }

        return EmpiricalTimewarpDistribution(
            liveSampleCount = live.size,
            medianDeskPrepSec = medianInt(deskList),
            meanDeskPrepSec = meanInt(deskList),
            medianCachedBootSec = medianInt(cachedList),
            meanCachedBootSec = meanInt(cachedList),
            medianNewProfileBootSec = medianInt(newProfileList),
            meanNewProfileBootSec = meanInt(newProfileList),
            totalUnpaidHoursAllShifts = round2(totalSecondsAll / 3600.0),
            totalFlsaStraightOwedUsd = round2(totalStraight),
            totalFlsa15xOvertimeOwedUsd = round2(totalOt15x),
            totalFlsa2xLiquidatedOwedUsd = round2(totalLiq2x)
        )
    }

    /**
     * Reconstructs a single historical shift (`isHistoricalBackfill = 1`) from an arrival (`T0`)
     * or ChargePoint plug-in (`T1`) timestamp and optional payroll clock-in (`T4`) timestamp,
     * applying the user's empirical median desk-search and boot durations (falling back to
     * conservative defaults if no live samples exist yet).
     */
    fun reconstructHistoricalShift(
        shiftDate: String,
        geofenceSite: String,
        t0ArrivedUtc: Long?,
        t1ChargePluggedUtc: Long?,
        t4PayrollInUtc: Long?,
        chargeSessionId: String? = null,
        assumeNewProfile: Boolean = false,
        distribution: EmpiricalTimewarpDistribution,
        baseHourlyRate: Double,
        shiftDiffRate: Double
    ): ShiftAuditLogEntity {
        val anchorStart = t1ChargePluggedUtc ?: t0ArrivedUtc ?: System.currentTimeMillis()
        val medianDesk = distribution.medianDeskPrepSec.takeIf { it > 0 } ?: 120
        val medianBoot = if (assumeNewProfile) {
            distribution.medianNewProfileBootSec.takeIf { it > 0 } ?: 360
        } else {
            distribution.medianCachedBootSec.takeIf { it > 0 } ?: 180
        }

        val estimatedTotalSec = if (t4PayrollInUtc != null && t4PayrollInUtc > anchorStart) {
            val availableGapSec = ((t4PayrollInUtc - anchorStart) / 1000L).toInt().coerceAtLeast(0)
            // Never exceed the physically elapsed window between parking/plug-in and payroll punch-in
            (medianDesk + medianBoot).coerceAtMost(availableGapSec)
        } else {
            medianDesk + medianBoot
        }

        val boundedDesk = medianDesk.coerceAtMost(estimatedTotalSec)
        val boundedBoot = (estimatedTotalSec - boundedDesk).coerceAtLeast(0)
        val reconstructedT4 = t4PayrollInUtc ?: (anchorStart + estimatedTotalSec * 1000L)
        val reconstructedT3 = reconstructedT4 - boundedBoot * 1000L
        val reconstructedT2 = reconstructedT3 - boundedDesk * 1000L

        val raw = ShiftAuditLogEntity(
            sessionId = "backfill_${shiftDate}_${chargeSessionId ?: anchorStart}",
            shiftDate = shiftDate,
            geofenceSite = geofenceSite.ifBlank { "WORK_SITE_PRIMARY" },
            t0ArrivedParkedUtc = t0ArrivedUtc,
            t1ChargePluggedUtc = t1ChargePluggedUtc,
            chargeSessionId = chargeSessionId,
            t2DeskSearchStartUtc = reconstructedT2,
            t3PcLoginStartUtc = reconstructedT3,
            pcProfileType = if (assumeNewProfile) "NEW_PROFILE" else "CACHED",
            t4TimewarpPaidUtc = reconstructedT4,
            deskPrepSeconds = boundedDesk,
            pcBootLoginSeconds = boundedBoot,
            totalUnpaidSeconds = boundedDesk + boundedBoot,
            isHistoricalBackfill = 1,
            appliedHourlyRate = baseHourlyRate,
            appliedDiffRate = shiftDiffRate,
            notes = "Empirical backfill from ${if (t1ChargePluggedUtc != null) "ChargePoint T1" else "Arrival T0"} using ${distribution.liveSampleCount} live sample(s).",
            syncStatus = "BACKFILLED"
        )
        return enrichShiftWithFlsaMath(raw, baseHourlyRate, shiftDiffRate)
    }

    /**
     * Scans saved free workplace charging sessions (`isFreeWorkSession == true`) and generates
     * conservative historical shift backfill records for any shift date that does not already
     * have a live watch audit logged.
     */
    fun backfillFromWorkplaceChargeSessions(
        chargeSessions: List<ChargeSessionEntity>,
        existingShiftLogs: List<ShiftAuditLogEntity>,
        distribution: EmpiricalTimewarpDistribution,
        baseHourlyRate: Double,
        shiftDiffRate: Double,
        geofenceSite: String
    ): List<ShiftAuditLogEntity> {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val existingDates = existingShiftLogs.map { it.shiftDate }.toSet()

        val seenDates = mutableSetOf<String>()
        val results = mutableListOf<ShiftAuditLogEntity>()

        for (session in chargeSessions.sortedBy { it.startTimeEpochMs }) {
            if (!session.isFreeWorkSession) continue
            val shiftDate = dateFormat.format(Date(session.startTimeEpochMs))
            if (shiftDate in existingDates || shiftDate in seenDates) continue
            seenDates.add(shiftDate)

            results.add(
                reconstructHistoricalShift(
                    shiftDate = shiftDate,
                    geofenceSite = geofenceSite,
                    t0ArrivedUtc = session.startTimeEpochMs - 60_000L, // ~60s before plug-in
                    t1ChargePluggedUtc = session.startTimeEpochMs,
                    t4PayrollInUtc = null,
                    chargeSessionId = "cp_${session.id}",
                    assumeNewProfile = false,
                    distribution = distribution,
                    baseHourlyRate = baseHourlyRate,
                    shiftDiffRate = shiftDiffRate
                )
            )
        }
        return results
    }

    // =====================================================================================
    // 2. GENERIC PRIVATE CUSTODY & OVERNIGHT EVIDENCE IMPORTER (ZERO HARDCODED PII)
    // =====================================================================================

    /**
     * Parses a user's private local JSON custody/anchor calendar file into tamper-evident
     * [CustodyDayRecordEntity] rows with deterministic SHA-256 verification hashes.
     *
     * Supported root JSON formats:
     *  - `[ { "dateIso": "2026-01-01", "overnightCustodian": "PARENT_A", ... }, ... ]`
     *  - `{ "records": [ ... ] }` or `{ "days": [ ... ] }`
     *
     * Accepts both camelCase and snake_case keys so users can author private JSON files
     * directly from spreadsheets or Python scripts without fragile formatting restrictions.
     */
    fun parseCustodyRecordsFromJson(jsonText: String): List<CustodyDayRecordEntity> {
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val array: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("records")
                    ?: root.optJSONArray("days")
                    ?: root.optJSONArray("custody_day_records")
                    ?: JSONArray()
            }
            else -> return emptyList()
        }

        val parsed = mutableListOf<CustodyDayRecordEntity>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val dateIso = obj.optString("dateIso").ifBlank { obj.optString("date_iso") }.trim()
            val parts = dateIso.split("-")
            if (parts.size != 3) continue
            val year = parts[0].toIntOrNull() ?: continue
            val month = parts[1].toIntOrNull()?.coerceIn(1, 12) ?: continue
            val quarter = ((month - 1) / 3) + 1

            val custodianRaw = obj.optString("overnightCustodian")
                .ifBlank { obj.optString("overnight_custodian") }
                .ifBlank { "PARENT_A" }
                .trim()
                .uppercase(Locale.US)

            val residenceTag = obj.optString("residenceTag")
                .ifBlank { obj.optString("residence_tag") }
                .ifBlank { "PRIMARY_HOME" }
                .trim()

            val scheduleRegime = obj.optString("scheduleRegime")
                .ifBlank { obj.optString("schedule_regime") }
                .ifBlank { "STANDARD" }
                .trim()

            val hadSchool = optBool(obj, "hadSchoolTransport", "had_school_transport")
            val hadTherapy = optBool(obj, "hadTherapySession", "had_therapy_session")
            val therapyMode = obj.optString("therapyMode")
                .ifBlank { obj.optString("therapy_mode") }
                .ifBlank { null }
            val hadMedical = optBool(obj, "hadMedicalDental", "had_medical_dental")
            val hadErrand = optBool(obj, "hadErrandOrGrocery", "had_errand_or_grocery")
            val hadHandoff = optBool(obj, "hadThirdPartyHandoff", "had_third_party_handoff")
            val hadEnrichment = optBool(obj, "hadEnrichmentActivity", "had_enrichment_activity")
            val manualOverride = optBool(obj, "manualOverride", "manual_override")
            val summaryNotes = obj.optString("summaryNotes")
                .ifBlank { obj.optString("summary_notes") }
                .ifBlank { obj.optString("notes") }
                .trim()

            val hash = computeCustodyDayHash(
                dateIso = dateIso,
                overnightCustodian = custodianRaw,
                residenceTag = residenceTag,
                scheduleRegime = scheduleRegime,
                hadSchoolTransport = hadSchool,
                hadTherapySession = hadTherapy,
                therapyMode = therapyMode,
                hadMedicalDental = hadMedical,
                hadErrandOrGrocery = hadErrand,
                hadThirdPartyHandoff = hadHandoff,
                hadEnrichmentActivity = hadEnrichment,
                summaryNotes = summaryNotes
            )

            parsed.add(
                CustodyDayRecordEntity(
                    dateIso = dateIso,
                    year = year,
                    month = month,
                    quarter = quarter,
                    overnightCustodian = custodianRaw,
                    residenceTag = residenceTag,
                    scheduleRegime = scheduleRegime,
                    hadSchoolTransport = hadSchool,
                    hadTherapySession = hadTherapy,
                    therapyMode = therapyMode,
                    hadMedicalDental = hadMedical,
                    hadErrandOrGrocery = hadErrand,
                    hadThirdPartyHandoff = hadHandoff,
                    hadEnrichmentActivity = hadEnrichment,
                    manualOverride = manualOverride,
                    verificationHashSha256 = hash,
                    summaryNotes = summaryNotes
                )
            )
        }
        return parsed
    }

    /**
     * Builds a single manual [CustodyDayRecordEntity] with automatic SHA-256 verification digest.
     */
    fun createManualCustodyDay(
        dateIso: String,
        overnightCustodian: String,
        residenceTag: String,
        scheduleRegime: String,
        hadSchoolTransport: Boolean = false,
        hadTherapySession: Boolean = false,
        therapyMode: String? = null,
        hadMedicalDental: Boolean = false,
        hadErrandOrGrocery: Boolean = false,
        hadThirdPartyHandoff: Boolean = false,
        hadEnrichmentActivity: Boolean = false,
        summaryNotes: String = ""
    ): CustodyDayRecordEntity? {
        val parts = dateIso.trim().split("-")
        if (parts.size != 3) return null
        val year = parts[0].toIntOrNull() ?: return null
        val month = parts[1].toIntOrNull()?.coerceIn(1, 12) ?: return null
        val quarter = ((month - 1) / 3) + 1
        val cleanCustodian = overnightCustodian.trim().uppercase(Locale.US).ifBlank { "PARENT_A" }
        val cleanResidence = residenceTag.trim().ifBlank { "PRIMARY_HOME" }
        val cleanRegime = scheduleRegime.trim().ifBlank { "STANDARD" }
        val cleanNotes = summaryNotes.trim()

        val hash = computeCustodyDayHash(
            dateIso = dateIso.trim(),
            overnightCustodian = cleanCustodian,
            residenceTag = cleanResidence,
            scheduleRegime = cleanRegime,
            hadSchoolTransport = hadSchoolTransport,
            hadTherapySession = hadTherapySession,
            therapyMode = therapyMode,
            hadMedicalDental = hadMedicalDental,
            hadErrandOrGrocery = hadErrandOrGrocery,
            hadThirdPartyHandoff = hadThirdPartyHandoff,
            hadEnrichmentActivity = hadEnrichmentActivity,
            summaryNotes = cleanNotes
        )

        return CustodyDayRecordEntity(
            dateIso = dateIso.trim(),
            year = year,
            month = month,
            quarter = quarter,
            overnightCustodian = cleanCustodian,
            residenceTag = cleanResidence,
            scheduleRegime = cleanRegime,
            hadSchoolTransport = hadSchoolTransport,
            hadTherapySession = hadTherapySession,
            therapyMode = therapyMode,
            hadMedicalDental = hadMedicalDental,
            hadErrandOrGrocery = hadErrandOrGrocery,
            hadThirdPartyHandoff = hadThirdPartyHandoff,
            hadEnrichmentActivity = hadEnrichmentActivity,
            manualOverride = true,
            verificationHashSha256 = hash,
            summaryNotes = cleanNotes
        )
    }

    /**
     * Rolls up imported & manually logged custody day records into annual + quarterly summaries.
     * Treats `PARENT_A` / `FATHER` / `PRIMARY` as Primary Custodian A and all other tags as B.
     */
    fun computeCustodySummariesByYear(records: List<CustodyDayRecordEntity>): List<CustodyYearSummary> {
        return records
            .groupBy { it.year }
            .entries
            .sortedByDescending { it.key }
            .map { (year, yearRecords) ->
                val parentA = yearRecords.count { isPrimaryCustodianTag(it.overnightCustodian) }
                val parentB = yearRecords.size - parentA
                val pct = if (yearRecords.isNotEmpty()) {
                    round2((parentA.toDouble() / yearRecords.size) * 100.0)
                } else 0.0

                val quarters = (1..4).associateWith { q ->
                    val qRecs = yearRecords.filter { it.quarter == q }
                    val qA = qRecs.count { isPrimaryCustodianTag(it.overnightCustodian) }
                    qA to (qRecs.size - qA)
                }

                CustodyYearSummary(
                    year = year,
                    totalDaysLogged = yearRecords.size,
                    parentAOvernights = parentA,
                    parentBOvernights = parentB,
                    parentAPercent = pct,
                    schoolTransportDays = yearRecords.count { it.hadSchoolTransport },
                    therapyDays = yearRecords.count { it.hadTherapySession },
                    medicalDentalDays = yearRecords.count { it.hadMedicalDental },
                    enrichmentDays = yearRecords.count { it.hadEnrichmentActivity },
                    verifiedHashCount = yearRecords.count { it.verificationHashSha256.length == 64 },
                    quarterlyBreakdown = quarters
                )
            }
    }

    /**
     * Returns a clean, PII-free JSON template users can save locally and populate privately
     * with their own calendar anchors before importing via Android's Storage Access Framework.
     */
    fun buildSamplePrivateCustodyJsonTemplate(): String {
        val sample = JSONObject().apply {
            put("schemaVersion", 1)
            put("note", "Keep your populated file strictly local on your device—never commit personal data to public GitHub repos.")
            put(
                "records",
                JSONArray().put(
                    JSONObject().apply {
                        put("dateIso", "2026-01-01")
                        put("overnightCustodian", "PARENT_A")
                        put("residenceTag", "PRIMARY_HOME")
                        put("scheduleRegime", "STANDARD")
                        put("hadSchoolTransport", false)
                        put("hadTherapySession", false)
                        put("therapyMode", JSONObject.NULL)
                        put("hadMedicalDental", false)
                        put("hadErrandOrGrocery", false)
                        put("hadThirdPartyHandoff", false)
                        put("hadEnrichmentActivity", false)
                        put("summaryNotes", "Example template entry")
                    }
                )
            )
        }
        return sample.toString(2)
    }

    // =====================================================================================
    // INTERNAL DETERMINISTIC HASHING & STATISTICS HELPERS
    // =====================================================================================

    fun computeCustodyDayHash(
        dateIso: String,
        overnightCustodian: String,
        residenceTag: String,
        scheduleRegime: String,
        hadSchoolTransport: Boolean,
        hadTherapySession: Boolean,
        therapyMode: String?,
        hadMedicalDental: Boolean,
        hadErrandOrGrocery: Boolean,
        hadThirdPartyHandoff: Boolean,
        hadEnrichmentActivity: Boolean,
        summaryNotes: String
    ): String {
        val canonical = listOf(
            dateIso,
            overnightCustodian,
            residenceTag,
            scheduleRegime,
            hadSchoolTransport.toString(),
            hadTherapySession.toString(),
            therapyMode.orEmpty(),
            hadMedicalDental.toString(),
            hadErrandOrGrocery.toString(),
            hadThirdPartyHandoff.toString(),
            hadEnrichmentActivity.toString(),
            summaryNotes
        ).joinToString("|")

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun isPrimaryCustodianTag(tag: String): Boolean {
        return when (tag.trim().uppercase(Locale.US)) {
            "PARENT_A", "FATHER", "PRIMARY", "CUSTODIAN_A" -> true
            else -> false
        }
    }

    private fun optBool(obj: JSONObject, vararg keys: String): Boolean {
        for (key in keys) {
            if (obj.has(key) && !obj.isNull(key)) {
                return obj.optBoolean(key, false)
            }
        }
        return false
    }

    private fun medianInt(sorted: List<Int>): Int {
        if (sorted.isEmpty()) return 0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            ((sorted[mid - 1] + sorted[mid]) / 2.0).roundToInt()
        }
    }

    private fun meanInt(values: List<Int>): Int {
        if (values.isEmpty()) return 0
        return values.average().roundToInt()
    }

    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
}
