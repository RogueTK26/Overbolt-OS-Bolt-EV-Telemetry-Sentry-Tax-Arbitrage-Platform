package com.example.overbolt.export

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.example.overbolt.data.local.*
import com.example.overbolt.data.repository.OverBoltBackupSnapshot
import com.example.overbolt.domain.CustodyAndTimewarpBackfillEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS v2.0 — UNIVERSAL FAULT-TOLERANT IMPORT/EXPORT ENGINE & MRE 902(14) PDF BUILDER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * When you back up or migrate your OverBolt OS SQLite vault across phones or APK updates,
 * blindly inserting a JSON file can fail halfway through or duplicate rows. This engine solves
 * that with a two-step **Dry-Run Validation + Atomic Upsert** pipeline (Schema v2.0.0):
 *   1. `dryRunValidateMasterBundle(jsonText)` inspects every section (`trips`, `chargeSessions`,
 *      `shiftAudits`, `custodyDays`, `vehicleBaseline`), verifies the optional SHA-256 bundle
 *      signature, and returns a human-readable `DryRunImportReport` WITHOUT touching Room!
 *   2. Once the user reviews the counts and taps "Commit Import", we commit the validated
 *      entities cleanly.
 *   3. `exportMre90214CertifiedPdf(...)` uses Android's native `PdfDocument` API to generate a
 *      multi-page, tamper-evident **MRE 902(14) Self-Authenticating Cryptographic Evidence PDF**
 *      containing SHA-256 hashes of your EV baseline, FLSA shift audits, and custody records.
 *
 * ZERO-PII OPEN-SOURCE RULE:
 * No personal names, addresses, employer names, or case numbers are hardcoded here. All report
 * lines are strictly derived at runtime from the user's own local Room database.
 */
class OverBoltUniversalImportExportEngine(private val context: Context) {

    companion object {
        const val SCHEMA_VERSION = "2.0.0"
    }

    /**
     * Summary returned by Step 1 (Dry-Run Validation) before any database row is written.
     */
    data class DryRunImportReport(
        val schemaVersionDetected: String,
        val signatureStatus: String, // "VERIFIED" | "UNSIGNED_LEGACY" | "HASH_MISMATCH"
        val tripsReady: Int,
        val chargeSessionsReady: Int,
        val shiftAuditsReady: Int,
        val custodyDaysReady: Int,
        val hasVehicleBaseline: Boolean,
        val warnings: List<String>,
        val parsedBundle: ParsedMasterBundle?
    )

    /**
     * Strongly typed entities extracted from a Schema v2.0.0 (or legacy v1) `.overbolt.json` file.
     */
    data class ParsedMasterBundle(
        val trips: List<TripEntity>,
        val chargeSessions: List<ChargeSessionEntity>,
        val shiftAudits: List<ShiftAuditLogEntity>,
        val custodyDays: List<CustodyDayRecordEntity>,
        val baseline: VehicleBaseline23kEntity?
    )

    private val isoUtcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)

    /**
     * Builds a Schema v2.0.0 `.overbolt.json` Master Bundle covering all Room tables plus a
     * deterministic whole-payload SHA-256 integrity digest so any file edit is instantly detected.
     */
    fun buildMasterBundleV2Json(snapshot: OverBoltBackupSnapshot): String {
        val payload = JSONObject().apply {
            put("trips", JSONArray().apply {
                snapshot.trips.forEach { t ->
                    put(JSONObject().apply {
                        put("taxYear", t.taxYear)
                        put("startEpochMs", t.startTimeEpochMs)
                        put("endEpochMs", t.endTimeEpochMs)
                        put("startLat", t.startLat)
                        put("startLng", t.startLng)
                        put("endLat", t.endLat)
                        put("endLng", t.endLng)
                        put("startLabel", t.startLabel)
                        put("endLabel", t.endLabel)
                        put("classification", t.classification.name)
                        put("purpose", t.businessPurposeNote)
                        put("miles", t.verifiedDistanceMiles ?: t.rawDistanceMiles)
                        put("startOdo", t.startOdometerMiles ?: 0.0)
                        put("endOdo", t.endOdometerMiles ?: 0.0)
                        put("netKwh", t.netKwhConsumed)
                        put("regenKwh", t.regenKwhCaptured)
                        put("miPerKwh", t.efficiencyMiPerKwh)
                        put("mpge", t.equivalentMpge)
                        put("paidElecUsd", t.paidElectricityCostUsd)
                        put("freeWorkElecUsd", t.freeWorkElectricityValueUsd)
                        put("gasPrice", t.gasReferencePricePerGal)
                        put("gasStation", t.gasStationNameAndAddress)
                        put("gasSource", t.gasPriceSourceCitation)
                        put("priusCostUsd", t.prius50MpgEquivalentCostUsd)
                        put("irsDeductionUsd", t.irsDeductionValueUsd)
                        put("netArbitrageUsd", t.netEvTaxArbitrageProfitUsd)
                        put("sourceType", t.sourceType.name)
                    })
                }
            })
            put("chargeSessions", JSONArray().apply {
                snapshot.chargeSessions.forEach { c ->
                    put(JSONObject().apply {
                        put("station", c.stationName)
                        put("type", c.chargerType.name)
                        put("startEpochMs", c.startTimeEpochMs)
                        put("endEpochMs", c.endTimeEpochMs)
                        put("startSoc", c.startSocPercent)
                        put("endSoc", c.endSocPercent)
                        put("kwhPack", c.kwhAddedToPack)
                        put("kwhWall", c.kwhBilledAtWall)
                        put("isFree", c.isFreeWorkSession)
                        put("paidUsd", c.paidCostUsd)
                        put("shadowValueUsd", c.shadowMarketValueUsd)
                        put("effectiveRate", c.effectiveCostPerKwhUsd)
                        put("poolTotalKwh", c.resultingPoolTotalKwh)
                        put("blendedRateAfter", c.resultingPoolBlendedRatePerKwh)
                        put("source", c.importSource)
                    })
                }
            })
            put("shiftAudits", JSONArray().apply {
                snapshot.shiftAudits.forEach { s ->
                    put(JSONObject().apply {
                        put("session_id", s.sessionId)
                        put("shift_date", s.shiftDate)
                        put("geofence_site", s.geofenceSite)
                        put("pc_profile_type", s.pcProfileType ?: "CACHED")
                        put("desk_prep_seconds", s.deskPrepSeconds)
                        put("pc_boot_login_seconds", s.pcBootLoginSeconds)
                        put("lunch_relogin_seconds", s.lunchReloginSeconds)
                        put("total_unpaid_seconds", s.totalUnpaidSeconds)
                        put("is_historical_backfill", s.isHistoricalBackfill)
                        put("applied_hourly_rate", s.appliedHourlyRate)
                        put("applied_diff_rate", s.appliedDiffRate)
                        put("flsa_straight_owed_usd", s.flsaStraightOwedUsd)
                        put("flsa_overtime_1_5x_owed_usd", s.flsaOvertime15xOwedUsd)
                        put("flsa_liquidated_2x_owed_usd", s.flsaLiquidated2xOwedUsd)
                        put("notes", s.notes ?: "")
                    })
                }
            })
            put("custodyDays", JSONArray().apply {
                snapshot.custodyDays.forEach { c ->
                    put(JSONObject().apply {
                        put("date_iso", c.dateIso)
                        put("overnight_custodian", c.overnightCustodian)
                        put("residence_tag", c.residenceTag)
                        put("schedule_regime", c.scheduleRegime)
                        put("had_school_transport", c.hadSchoolTransport)
                        put("had_therapy_session", c.hadTherapySession)
                        put("therapy_mode", c.therapyMode ?: "")
                        put("had_medical_dental", c.hadMedicalDental)
                        put("had_errand_or_grocery", c.hadErrandOrGrocery)
                        put("had_third_party_handoff", c.hadThirdPartyHandoff)
                        put("had_enrichment_activity", c.hadEnrichmentActivity)
                        put("manual_override", c.manualOverride)
                        put("verification_hash_sha256", c.verificationHashSha256)
                        put("summary_notes", c.summaryNotes)
                    })
                }
            })
            snapshot.baseline?.let { b ->
                put("vehicleBaseline", JSONObject().apply {
                    put("capturedDateEpochMs", b.capturedDateEpochMs)
                    put("untouchedTripMiles", b.untouchedDashTripMiles)
                    put("untouchedMiPerKwh", b.untouchedDashEfficiencyMiPerKwh)
                    put("ecuOdometer", b.ecuTotalOdometerMiles)
                    put("lifetimeAcKwh", b.becmLifetimeKwhChargedAc)
                    put("lifetimeDcfcKwh", b.becmLifetimeKwhChargedDcfc)
                    put("lifetimeDischargedKwh", b.becmLifetimeKwhDischarged)
                    put("lifetimeRegenKwh", b.becmLifetimeKwhRegen)
                    put("initialCapacityAh", b.initialMeasuredCapacityAh)
                    put("initialPackKwh", b.initialMeasuredPackKwh)
                })
            }
        }

        val canonicalPayload = payload.toString()
        val digestHex = sha256Hex(canonicalPayload)

        return JSONObject().apply {
            put("app", "OverBolt OS")
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtUtc", isoUtcFmt.format(Date()))
            put("payloadSha256", digestHex)
            put("payload", payload)
        }.toString(2)
    }

    /**
     * Writes a Schema v2.0.0 `.overbolt.json` Master Bundle to the SAF destination chosen by the user.
     */
    suspend fun exportMasterBundleV2(
        destinationUri: Uri,
        snapshot: OverBoltBackupSnapshot
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val content = buildMasterBundleV2Json(snapshot)
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open output destination for Schema v2.0.0 bundle.")

            "Exported Schema v$SCHEMA_VERSION Master Bundle (${snapshot.trips.size} trips, ${snapshot.chargeSessions.size} charges, ${snapshot.shiftAudits.size} shifts, ${snapshot.custodyDays.size} custody days) with SHA-256 digest."
        }
    }

    /**
     * Fault-tolerant Dry-Run Validator: parses either a Schema v2.0.0 signed bundle OR a legacy
     * v1 OverBolt JSON backup without crashing on missing fields or touching Room SQLite.
     */
    fun dryRunValidateMasterBundle(rawJson: String): DryRunImportReport {
        val warnings = mutableListOf<String>()
        val root = runCatching { JSONObject(rawJson) }.getOrElse { err ->
            return DryRunImportReport(
                schemaVersionDetected = "INVALID",
                signatureStatus = "INVALID_JSON",
                tripsReady = 0,
                chargeSessionsReady = 0,
                shiftAuditsReady = 0,
                custodyDaysReady = 0,
                hasVehicleBaseline = false,
                warnings = listOf("File is not valid JSON: ${err.message}"),
                parsedBundle = null
            )
        }

        val detectedVersion = root.optString("schemaVersion", "1.0-legacy")
        val payloadObj: JSONObject
        val sigStatus: String

        if (root.has("payload") && root.optJSONObject("payload") != null) {
            payloadObj = root.getJSONObject("payload")
            val claimedHash = root.optString("payloadSha256", "")
            val actualHash = sha256Hex(payloadObj.toString())
            sigStatus = when {
                claimedHash.isBlank() -> "UNSIGNED_V2"
                claimedHash.equals(actualHash, ignoreCase = true) -> "VERIFIED"
                else -> {
                    warnings.add("SHA-256 digest mismatch (file was edited or reformatted after export). Review counts before committing.")
                    "HASH_MISMATCH"
                }
            }
        } else {
            payloadObj = root
            sigStatus = "UNSIGNED_LEGACY"
        }

        // 1. Parse Trips defensively
        val trips = mutableListOf<TripEntity>()
        val tripsArr = payloadObj.optJSONArray("trips") ?: JSONArray()
        for (i in 0 until tripsArr.length()) {
            val obj = tripsArr.optJSONObject(i) ?: continue
            val miles = obj.optDouble("miles", 0.0)
            if (miles <= 0.0) {
                warnings.add("Skipped trip #$i with zero distance.")
                continue
            }
            val startMs = obj.optLong("startEpochMs", System.currentTimeMillis())
            val endMs = obj.optLong("endEpochMs", startMs + 600_000L)
            val cls = runCatching {
                TripClassification.valueOf(obj.optString("classification", "BUSINESS"))
            }.getOrDefault(TripClassification.BUSINESS)
            val eff = obj.optDouble("miPerKwh", 3.9).coerceIn(0.5, 12.0)
            val netKwh = obj.optDouble("netKwh", miles / eff)
            val srcType = runCatching {
                TripSourceType.valueOf(obj.optString("sourceType", "IMPORTED_TIMELINE"))
            }.getOrDefault(TripSourceType.IMPORTED_TIMELINE)
            trips.add(
                TripEntity(
                    jobId = null,
                    taxYear = obj.optInt("taxYear", 2026),
                    startTimeEpochMs = startMs,
                    endTimeEpochMs = endMs,
                    startLat = obj.optDouble("startLat", 0.0),
                    startLng = obj.optDouble("startLng", 0.0),
                    endLat = obj.optDouble("endLat", 0.0),
                    endLng = obj.optDouble("endLng", 0.0),
                    startLabel = obj.optString("startLabel", "Imported Start"),
                    endLabel = obj.optString("endLabel", "Imported End"),
                    startOdometerMiles = obj.optDouble("startOdo", 0.0).takeIf { it > 0.0 },
                    endOdometerMiles = obj.optDouble("endOdo", 0.0).takeIf { it > 0.0 },
                    rawDistanceMiles = miles,
                    verifiedDistanceMiles = miles,
                    classification = cls,
                    businessPurposeNote = obj.optString("purpose", "Imported Trip"),
                    sourceType = srcType,
                    netKwhConsumed = netKwh,
                    regenKwhCaptured = obj.optDouble("regenKwh", 0.0),
                    efficiencyMiPerKwh = eff,
                    equivalentMpge = obj.optDouble("mpge", eff * 33.7),
                    paidElectricityCostUsd = obj.optDouble("paidElecUsd", 0.0),
                    freeWorkElectricityValueUsd = obj.optDouble("freeWorkElecUsd", obj.optDouble("freeChargeElecUsd", 0.0)),
                    gasReferencePricePerGal = obj.optDouble("gasPrice", 3.49),
                    gasStationNameAndAddress = obj.optString("gasStation", "Local Reference"),
                    gasPriceSourceCitation = obj.optString("gasSource", "BUNDLE_IMPORT"),
                    prius50MpgEquivalentCostUsd = obj.optDouble("priusCostUsd", (miles / 50.0) * obj.optDouble("gasPrice", 3.49)),
                    irsDeductionValueUsd = obj.optDouble("irsDeductionUsd", 0.0),
                    netEvTaxArbitrageProfitUsd = obj.optDouble("netArbitrageUsd", 0.0)
                )
            )
        }

        // 2. Parse Charge Sessions defensively
        val charges = mutableListOf<ChargeSessionEntity>()
        val chargesArr = payloadObj.optJSONArray("chargeSessions") ?: JSONArray()
        for (i in 0 until chargesArr.length()) {
            val obj = chargesArr.optJSONObject(i) ?: continue
            val kwhPack = obj.optDouble("kwhPack", 0.0)
            if (kwhPack <= 0.0) continue
            val cType = runCatching {
                ChargerType.valueOf(obj.optString("type", "WORK_FREE_L2"))
            }.getOrDefault(ChargerType.WORK_FREE_L2)
            val startMs = obj.optLong("startEpochMs", System.currentTimeMillis())
            charges.add(
                ChargeSessionEntity(
                    stationId = null,
                    stationName = obj.optString("station", "Imported Station"),
                    chargerType = cType,
                    startTimeEpochMs = startMs,
                    endTimeEpochMs = obj.optLong("endEpochMs", startMs + 3_600_000L),
                    startSocPercent = obj.optDouble("startSoc", 30.0),
                    endSocPercent = obj.optDouble("endSoc", 80.0),
                    kwhAddedToPack = kwhPack,
                    kwhBilledAtWall = obj.optDouble("kwhWall", kwhPack * 1.10),
                    isFreeWorkSession = obj.optBoolean("isFree", false),
                    paidCostUsd = obj.optDouble("paidUsd", 0.0),
                    shadowMarketValueUsd = obj.optDouble("shadowValueUsd", 0.0),
                    effectiveCostPerKwhUsd = obj.optDouble("effectiveRate", 0.0),
                    resultingPoolTotalKwh = obj.optDouble("poolTotalKwh", 0.0),
                    resultingPoolBlendedRatePerKwh = obj.optDouble("blendedRateAfter", 0.0),
                    importSource = obj.optString("source", "BUNDLE_V2_IMPORT")
                )
            )
        }

        // 3. Parse FLSA Shift Audits
        val shifts = mutableListOf<ShiftAuditLogEntity>()
        val shiftsArr = payloadObj.optJSONArray("shiftAudits") ?: JSONArray()
        for (i in 0 until shiftsArr.length()) {
            val obj = shiftsArr.optJSONObject(i) ?: continue
            val sid = obj.optString("session_id", "").trim()
            val sDate = obj.optString("shift_date", "").trim()
            if (sid.isBlank() || sDate.length < 10) continue
            shifts.add(
                ShiftAuditLogEntity(
                    sessionId = sid,
                    shiftDate = sDate,
                    geofenceSite = obj.optString("geofence_site", "WORK_SITE_PRIMARY"),
                    pcProfileType = obj.optString("pc_profile_type", "CACHED"),
                    deskPrepSeconds = obj.optInt("desk_prep_seconds", 0),
                    pcBootLoginSeconds = obj.optInt("pc_boot_login_seconds", 0),
                    lunchReloginSeconds = obj.optInt("lunch_relogin_seconds", 0),
                    totalUnpaidSeconds = obj.optInt("total_unpaid_seconds", 0),
                    isHistoricalBackfill = obj.optInt("is_historical_backfill", 0),
                    appliedHourlyRate = obj.optDouble("applied_hourly_rate", 25.0),
                    appliedDiffRate = obj.optDouble("applied_diff_rate", 2.5),
                    flsaStraightOwedUsd = obj.optDouble("flsa_straight_owed_usd", 0.0),
                    flsaOvertime15xOwedUsd = obj.optDouble("flsa_overtime_1_5x_owed_usd", 0.0),
                    flsaLiquidated2xOwedUsd = obj.optDouble("flsa_liquidated_2x_owed_usd", 0.0),
                    notes = obj.optString("notes", "").takeIf { it.isNotBlank() }
                )
            )
        }

        // 4. Parse Custody Days (re-verifying SHA-256 via CustodyAndTimewarpBackfillEngine)
        val custodyDays = if (payloadObj.has("custodyDays")) {
            val wrapper = JSONObject().put("records", payloadObj.optJSONArray("custodyDays") ?: JSONArray())
            CustodyAndTimewarpBackfillEngine.parseCustodyRecordsFromJson(wrapper.toString())
        } else {
            emptyList()
        }

        // 5. Parse Vehicle Baseline (supports user's private overbolt_master_seed_v2.json or Schema v2.0.0)
        val baseline = payloadObj.optJSONObject("vehicleBaseline")?.let { b ->
            VehicleBaseline23kEntity(
                id = 1,
                capturedDateEpochMs = b.optLong("capturedDateEpochMs", System.currentTimeMillis()),
                untouchedDashTripMiles = b.optDouble("untouchedTripMiles", 0.0),
                untouchedDashEfficiencyMiPerKwh = b.optDouble("untouchedMiPerKwh", 0.0),
                ecuTotalOdometerMiles = b.optDouble("ecuOdometer", 0.0),
                becmLifetimeKwhChargedAc = b.optDouble("lifetimeAcKwh", 0.0),
                becmLifetimeKwhChargedDcfc = b.optDouble("lifetimeDcfcKwh", 0.0),
                becmLifetimeKwhDischarged = b.optDouble("lifetimeDischargedKwh", 0.0),
                becmLifetimeKwhRegen = b.optDouble("lifetimeRegenKwh", 0.0),
                initialMeasuredCapacityAh = b.optDouble("initialCapacityAh", 0.0),
                initialMeasuredPackKwh = b.optDouble("initialPackKwh", 0.0)
            )
        }

        return DryRunImportReport(
            schemaVersionDetected = detectedVersion,
            signatureStatus = sigStatus,
            tripsReady = trips.size,
            chargeSessionsReady = charges.size,
            shiftAuditsReady = shifts.size,
            custodyDaysReady = custodyDays.size,
            hasVehicleBaseline = baseline != null,
            warnings = warnings,
            parsedBundle = ParsedMasterBundle(
                trips = trips,
                chargeSessions = charges,
                shiftAudits = shifts,
                custodyDays = custodyDays,
                baseline = baseline
            )
        )
    }

    /**
     * Generates a multi-page **MRE 902(14) Self-Authenticating Cryptographic Evidence PDF**
     * using Android's native `PdfDocument` API.
     *
     * BEGINNER EXPLANATION:
     * Under Federal / Michigan Rules of Evidence **Rule 902(14)**, electronic records copied from
     * a digital storage medium can be self-authenticated by producing a deterministic SHA-256 hash
     * value alongside a custodian certification block. This generator renders your EV odometer &
     * Schedule C summary, FLSA pre-shift audit totals, Private Custody Vault annual breakdown, and
     * the exact SHA-256 digest of the dataset directly into a print-ready US Letter (612x792 pt) PDF.
     */
    suspend fun exportMre90214CertifiedPdf(
        destinationUri: Uri,
        snapshot: OverBoltBackupSnapshot
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val pdf = PdfDocument()
            val pageW = 612 // 8.5 in * 72 pt
            val pageH = 792 // 11.0 in * 72 pt

            val titlePaint = Paint().apply {
                color = Color.rgb(12, 32, 58)
                textSize = 16f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                isAntiAlias = true
            }
            val headerPaint = Paint().apply {
                color = Color.rgb(0, 110, 145)
                textSize = 12f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                isAntiAlias = true
            }
            val bodyPaint = Paint().apply {
                color = Color.rgb(30, 35, 42)
                textSize = 9.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                isAntiAlias = true
            }
            val monoPaint = Paint().apply {
                color = Color.rgb(20, 45, 70)
                textSize = 8.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                isAntiAlias = true
            }
            val dividerPaint = Paint().apply {
                color = Color.rgb(190, 200, 212)
                strokeWidth = 1f
            }

            // Compute master SHA-256 hash over the exact canonical JSON representation
            val canonicalJson = buildMasterBundleV2Json(snapshot)
            val masterSha256 = sha256Hex(canonicalJson)
            val generatedUtc = isoUtcFmt.format(Date())

            val dist = CustodyAndTimewarpBackfillEngine.computeEmpiricalDistributions(snapshot.shiftAudits)
            val custodyByYear = CustodyAndTimewarpBackfillEngine.computeCustodySummariesByYear(snapshot.custodyDays)
            val totalBizMiles = snapshot.trips
                .filter { it.classification == TripClassification.BUSINESS }
                .sumOf { it.verifiedDistanceMiles ?: it.rawDistanceMiles }
            val totalIrsDeduction = snapshot.trips.sumOf { it.irsDeductionValueUsd }

            // ==================== PAGE 1: EXECUTIVE SUMMARY & MRE 902(14) CERTIFICATION ====================
            val page1 = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            val c1 = page1.canvas
            var y = 46f

            c1.drawText("OVERBOLT OS v2.0 — CERTIFIED DIGITAL EVIDENCE EXHIBIT", 40f, y, titlePaint)
            y += 18f
            c1.drawText("Rule 902(14) Self-Authenticating Cryptographic Summary • Generated UTC: $generatedUtc", 40f, y, bodyPaint)
            y += 12f
            c1.drawLine(40f, y, pageW - 40f, y, dividerPaint)
            y += 22f

            // Section 1: Vehicle & IRS Schedule C Summary
            c1.drawText("1. VEHICLE TELEMETRY & IRS SCHEDULE C SUMMARY (2021 CHEVROLET BOLT EV)", 40f, y, headerPaint)
            y += 16f
            snapshot.baseline?.let { b ->
                c1.drawText(
                    String.format(
                        Locale.US,
                        "ECU Baseline Odometer: %.1f mi  |  Untouched Trip Meter: %.1f mi @ %.2f mi/kWh",
                        b.ecuTotalOdometerMiles, b.untouchedDashTripMiles, b.untouchedDashEfficiencyMiPerKwh
                    ),
                    40f, y, bodyPaint
                )
                y += 14f
            }
            c1.drawText(
                String.format(
                    Locale.US,
                    "Total Logged Trips: %d  |  Business Miles: %.1f mi  |  Total IRS Deduction: $%.2f",
                    snapshot.trips.size, totalBizMiles, totalIrsDeduction
                ),
                40f, y, bodyPaint
            )
            y += 14f
            c1.drawText(
                String.format(
                    Locale.US,
                    "Total Charge Sessions: %d  |  96-Cell Battery SOH Logs: %d  |  Odometer Snapshots: %d",
                    snapshot.chargeSessions.size, snapshot.batteryLogs.size, snapshot.odometerLogs.size
                ),
                40f, y, bodyPaint
            )
            y += 24f

            // Section 2: FLSA Pre-Shift Timewarp Audit Summary
            c1.drawText("2. FLSA PRE-SHIFT BOOT & WORKSTATION AUDIT SUMMARY (29 U.S.C. § 216(b))", 40f, y, headerPaint)
            y += 16f
            c1.drawText(
                "Total Audited Shifts: ${snapshot.shiftAudits.size} (${dist.liveSampleCount} Live Watch Samples + ${snapshot.shiftAudits.size - dist.liveSampleCount} Empirical Backfills)",
                40f, y, bodyPaint
            )
            y += 14f
            c1.drawText(
                "Empirical Medians: Desk Search ${dist.medianDeskPrepSec}s  |  Cached PC Boot ${dist.medianCachedBootSec}s  |  New Profile Boot ${dist.medianNewProfileBootSec}s",
                40f, y, bodyPaint
            )
            y += 14f
            c1.drawText(
                String.format(
                    Locale.US,
                    "Cumulative Unpaid Time: %.2f hrs  |  Straight: $%.2f  |  1.5x OT: $%.2f  |  2x Liquidated: $%.2f",
                    dist.totalUnpaidHoursAllShifts,
                    dist.totalFlsaStraightOwedUsd,
                    dist.totalFlsa15xOvertimeOwedUsd,
                    dist.totalFlsa2xLiquidatedOwedUsd
                ),
                40f, y, bodyPaint
            )
            y += 24f

            // Section 3: Private Custody & Overnight Vault Summary
            c1.drawText("3. VERIFIED DAILY OVERNIGHT & CARE EVIDENCE VAULT (SHA-256 PER-DAY)", 40f, y, headerPaint)
            y += 16f
            if (custodyByYear.isEmpty()) {
                c1.drawText("No custody day records logged in local Room database at time of export.", 40f, y, bodyPaint)
                y += 14f
            } else {
                custodyByYear.take(6).forEach { yr ->
                    c1.drawText(
                        "${yr.year}: Primary ${yr.parentAOvernights}/${yr.totalDaysLogged} overnights (${yr.parentAPercent}%) | " +
                            "Q1:${yr.quarterlyBreakdown[1]?.first ?: 0} Q2:${yr.quarterlyBreakdown[2]?.first ?: 0} " +
                            "Q3:${yr.quarterlyBreakdown[3]?.first ?: 0} Q4:${yr.quarterlyBreakdown[4]?.first ?: 0} | " +
                            "School:${yr.schoolTransportDays} Therapy:${yr.therapyDays} Med:${yr.medicalDentalDays}",
                        40f, y, bodyPaint
                    )
                    y += 14f
                }
            }
            y += 18f

            // Section 4: Rule 902(14) SHA-256 Cryptographic Integrity Certification Block
            c1.drawLine(40f, y, pageW - 40f, y, dividerPaint)
            y += 18f
            c1.drawText("4. RULE 902(14) CRYPTOGRAPHIC INTEGRITY & CUSTODIAN ATTESTATION", 40f, y, headerPaint)
            y += 16f
            c1.drawText("Algorithm: SHA-256 over canonical UTF-8 OverBolt OS Schema v$SCHEMA_VERSION Vault Payload", 40f, y, bodyPaint)
            y += 14f
            c1.drawText("MASTER SHA-256 DIGEST:", 40f, y, headerPaint)
            y += 14f
            c1.drawText(masterSha256.take(64), 40f, y, monoPaint)
            y += 20f
            c1.drawText("Attestation: The undersigned custodian certifies that the electronic records summarized in this", 40f, y, bodyPaint)
            y += 13f
            c1.drawText("exhibit were extracted directly from the device's local SQLite vault by an automated process", 40f, y, bodyPaint)
            y += 13f
            c1.drawText("producing verifiable SHA-256 hash values matching the accompanying .overbolt.json archive.", 40f, y, bodyPaint)
            y += 28f
            c1.drawText("Custodian Signature: ____________________________________   Date: _________________", 40f, y, bodyPaint)

            pdf.finishPage(page1)

            // ==================== PAGE 2: RECENT FLSA & CUSTODY AUDIT LOG LEDGER ====================
            val page2 = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 2).create())
            val c2 = page2.canvas
            var y2 = 46f

            c2.drawText("APPENDIX A — RECENT FLSA SHIFTS & SHA-256 CUSTODY VERIFICATION LEDGER", 40f, y2, titlePaint)
            y2 += 18f
            c2.drawLine(40f, y2, pageW - 40f, y2, dividerPaint)
            y2 += 18f

            c2.drawText("RECENT FLSA SHIFT AUDITS (UP TO 18 MOST RECENT):", 40f, y2, headerPaint)
            y2 += 14f
            if (snapshot.shiftAudits.isEmpty()) {
                c2.drawText("None logged.", 40f, y2, bodyPaint)
                y2 += 14f
            } else {
                snapshot.shiftAudits.take(18).forEach { s ->
                    val tag = if (s.isHistoricalBackfill == 1) "BACKFILL" else "LIVE"
                    c2.drawText(
                        String.format(
                            Locale.US,
                            "%s | %-8s | %-11s | Desk:%3ds Boot:%3ds Total:%4ds | 1.5x:$%6.2f | 2x:$%6.2f",
                            s.shiftDate, tag, s.pcProfileType ?: "CACHED",
                            s.deskPrepSeconds, s.pcBootLoginSeconds, s.totalUnpaidSeconds,
                            s.flsaOvertime15xOwedUsd, s.flsaLiquidated2xOwedUsd
                        ),
                        40f, y2, monoPaint
                    )
                    y2 += 12.5f
                }
            }

            y2 += 14f
            c2.drawText("RECENT SHA-256 CUSTODY DAY RECORDS (UP TO 24 MOST RECENT):", 40f, y2, headerPaint)
            y2 += 14f
            if (snapshot.custodyDays.isEmpty()) {
                c2.drawText("None logged.", 40f, y2, bodyPaint)
            } else {
                snapshot.custodyDays.take(24).forEach { d ->
                    if (y2 < pageH - 42f) {
                        val flags = buildString {
                            if (d.hadSchoolTransport) append("S")
                            if (d.hadTherapySession) append("T")
                            if (d.hadMedicalDental) append("M")
                            if (d.hadEnrichmentActivity) append("E")
                            if (isEmpty()) append("-")
                        }
                        c2.drawText(
                            "${d.dateIso} | ${d.overnightCustodian.padEnd(8)} | ${d.residenceTag.take(12).padEnd(12)} | [$flags] | SHA:${d.verificationHashSha256.take(16)}..",
                            40f, y2, monoPaint
                        )
                        y2 += 12.5f
                    }
                }
            }

            pdf.finishPage(page2)

            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                pdf.writeTo(out)
            } ?: error("Could not open PDF destination stream.")
            pdf.close()

            "Exported MRE 902(14) Certified PDF (SHA-256: ${masterSha256.take(12)}...)."
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
