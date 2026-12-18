package com.example.overbolt.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.overbolt.data.local.BatteryHealth96CellEntity
import com.example.overbolt.data.local.OverBoltDatabase
import com.example.overbolt.data.repository.OverBoltBackupSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Configurable mechanic specialty types for the Independent Mechanic Finder.
 * Defaults to INDEPENDENT_EV so EV drivers immediately find certified independent EV shops,
 * while letting anyone switch to General Independent, Hybrid/EV Battery, or Tire/Brake service.
 */
enum class MechanicSpecialty(
    val id: String,
    val shortLabel: String,
    val mapsQuery: String
) {
    INDEPENDENT_EV(
        id = "INDEPENDENT_EV",
        shortLabel = "Independent EV (Default)",
        mapsQuery = "independent EV electric vehicle repair mechanic"
    ),
    GENERAL_INDEPENDENT(
        id = "GENERAL_INDEPENDENT",
        shortLabel = "General Independent",
        mapsQuery = "independent auto repair mechanic near me"
    ),
    HYBRID_EV_BATTERY(
        id = "HYBRID_EV_BATTERY",
        shortLabel = "EV / Hybrid Battery",
        mapsQuery = "independent hybrid electric vehicle battery specialist"
    ),
    TIRES_BRAKES(
        id = "TIRES_BRAKES",
        shortLabel = "Tires, Brakes & Susp.",
        mapsQuery = "independent tire brake alignment suspension shop"
    );

    companion object {
        fun fromId(id: String): MechanicSpecialty =
            entries.firstOrNull { it.id == id } ?: INDEPENDENT_EV
    }
}

/**
 * Best free public resources for finding independent local & EV-certified mechanics (zero API key required).
 */
enum class MechanicLookupProvider(
    val id: String,
    val label: String,
    val directoryUrl: String?
) {
    LOCAL_MAPS(
        id = "LOCAL_MAPS",
        label = "Local Maps Search",
        directoryUrl = null
    ),
    EV_REPAIR_DIRECTORY(
        id = "EV_REPAIR_DIRECTORY",
        label = "EV Repair Directory (Free)",
        directoryUrl = "https://evrepairdirectory.com"
    ),
    EV_SERVICE_GUIDE(
        id = "EV_SERVICE_GUIDE",
        label = "EV Service Guide (Free)",
        directoryUrl = "https://evserviceguide.com"
    ),
    GET_EV_CAR(
        id = "GET_EV_CAR",
        label = "GetEVCar Directory (Free)",
        directoryUrl = "https://getevcar.com"
    );

    companion object {
        fun fromId(id: String): MechanicLookupProvider =
            entries.firstOrNull { it.id == id } ?: LOCAL_MAPS
    }
}

/**
 * =========================================================================================
 * OVERBOLT OS — 4-TAB IRS SCHEDULE C .XLSX EXPORTER, JSON BACKUP & DIAGNOSTIC EMAILER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * An Excel `.xlsx` file is secretly just a standard `.zip` archive containing a handful of
 * clean XML files! By generating those XML worksheets directly in pure Kotlin with Java's
 * built-in `ZipOutputStream`, we get a 100% genuine, Android-safe multi-tab `.xlsx` workbook
 * with ZERO heavy Apache POI dependencies — and saving via Android's Storage Access Framework
 * (`CreateDocument`) lets you save straight to your **Google Drive** with zero extra permissions!
 */
class OverBoltExporterAndDiagnostics(private val context: Context) {

    private val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /**
     * Writes a 4-worksheet `.xlsx` Excel workbook directly to the SAF Uri chosen by the user
     * (local Downloads OR directly inside Google Drive!).
     */
    suspend fun exportScheduleCXlsx(
        uri: Uri,
        snapshot: OverBoltBackupSnapshot
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val out: OutputStream = context.contentResolver.openOutputStream(uri)
                ?: error("Could not open export destination")

            ZipOutputStream(out).use { zip ->
                writeZipEntry(zip, "[Content_Types].xml", contentTypesXml())
                writeZipEntry(zip, "_rels/.rels", rootRelsXml())
                writeZipEntry(zip, "xl/workbook.xml", workbookXml())
                writeZipEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml())
                writeZipEntry(zip, "xl/worksheets/sheet1.xml", buildTripsSheetXml(snapshot))
                writeZipEntry(zip, "xl/worksheets/sheet2.xml", buildChargingSheetXml(snapshot))
                writeZipEntry(zip, "xl/worksheets/sheet3.xml", buildBatteryHealthSheetXml(snapshot))
                writeZipEntry(zip, "xl/worksheets/sheet4.xml", buildOdometerVaultSheetXml(snapshot))
                writeZipEntry(zip, "xl/worksheets/sheet5.xml", buildFlsaShiftAuditSheetXml(snapshot))
                writeZipEntry(zip, "xl/worksheets/sheet6.xml", buildCustodyEvidenceSheetXml(snapshot))
            }

            "Exported 6-tab OverBolt OS workbook (${snapshot.trips.size} trips, ${snapshot.chargeSessions.size} charges, ${snapshot.shiftAudits.size} shifts, ${snapshot.custodyDays.size} custody days)."
        }
    }

    /**
     * Absorbed MileAudit Pro §3.2:
     * Executes `PRAGMA wal_checkpoint(TRUNCATE)` on the active Room SQLite connection before
     * streaming `overbolt_os.db` to a user-selected Storage Access Framework URI.
     */
    suspend fun exportSqliteDatabaseBackup(
        uri: Uri,
        database: OverBoltDatabase
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { cursor ->
                if (cursor.moveToFirst()) {
                    // Consume checkpoint cursor so SQLite completes WAL truncation cleanly
                    cursor.getInt(0)
                }
            }
            val dbFile = context.getDatabasePath("overbolt_os.db")
            require(dbFile.exists()) { "SQLite vault file overbolt_os.db not found yet." }
            context.contentResolver.openOutputStream(uri)?.use { out ->
                dbFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Could not open SQLite .db destination stream.")
            "Exported WAL-checkpointed SQLite vault (${dbFile.length() / 1024} KB)."
        }
    }

    /**
     * Builds the full JSON snapshot string for either Android's Storage Access Framework (local
     * folder / user-chosen cloud provider) OR a user-configured WebDAV / NAS / HTTP PUT endpoint.
     * Never connects to any hardcoded Google or cloud account by default.
     */
    fun buildFullJsonBackupString(snapshot: OverBoltBackupSnapshot): String {
        val root = JSONObject().apply {
            put("app", "OverBolt OS")
            put("exportedAt", dateFmt.format(Date()))
            put("tripCount", snapshot.trips.size)
            put("trips", JSONArray().apply {
                snapshot.trips.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("taxYear", t.taxYear)
                        put("startEpochMs", t.startTimeEpochMs)
                        put("miles", t.verifiedDistanceMiles ?: t.rawDistanceMiles)
                        put("classification", t.classification.name)
                        put("purpose", t.businessPurposeNote)
                        put("startOdo", t.startOdometerMiles ?: 0.0)
                        put("endOdo", t.endOdometerMiles ?: 0.0)
                        put("miPerKwh", t.efficiencyMiPerKwh)
                        put("paidElecUsd", t.paidElectricityCostUsd)
                        put("freeChargeElecUsd", t.freeWorkElectricityValueUsd)
                        put("gasPrice", t.gasReferencePricePerGal)
                        put("gasStation", t.gasStationNameAndAddress)
                        put("gasSource", t.gasPriceSourceCitation)
                        put("irsDeductionUsd", t.irsDeductionValueUsd)
                        put("netArbitrageUsd", t.netEvTaxArbitrageProfitUsd)
                    })
                }
            })
            put("chargeSessions", JSONArray().apply {
                snapshot.chargeSessions.forEach { c ->
                    put(JSONObject().apply {
                        put("station", c.stationName)
                        put("type", c.chargerType.name)
                        put("kwhPack", c.kwhAddedToPack)
                        put("isFree", c.isFreeWorkSession)
                        put("paidUsd", c.paidCostUsd)
                        put("blendedRateAfter", c.resultingPoolBlendedRatePerKwh)
                    })
                }
            })
            snapshot.baseline?.let { b ->
                put("vehicleBaseline", JSONObject().apply {
                    put("untouchedTripMiles", b.untouchedDashTripMiles)
                    put("untouchedMiPerKwh", b.untouchedDashEfficiencyMiPerKwh)
                    put("ecuOdometer", b.ecuTotalOdometerMiles)
                    put("lifetimeAcKwh", b.becmLifetimeKwhChargedAc)
                    put("lifetimeDcfcKwh", b.becmLifetimeKwhChargedDcfc)
                    put("lifetimeRegenKwh", b.becmLifetimeKwhRegen)
                })
            }
        }
        return root.toString(2)
    }

    /**
     * Exports a complete JSON snapshot of your OverBolt OS SQLite vault to whichever local folder
     * or personal cloud provider you pick in Android's system save picker.
     */
    suspend fun exportFullJsonBackup(
        uri: Uri,
        snapshot: OverBoltBackupSnapshot
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildFullJsonBackupString(snapshot)
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(payload.toByteArray(Charsets.UTF_8))
            } ?: error("Could not open JSON backup output stream")

            "Backed up full OverBolt OS vault (${snapshot.trips.size} trips, ${snapshot.batteryLogs.size} SOH logs) to JSON."
        }
    }

    /**
     * Uploads the JSON vault snapshot via HTTP PUT to a user-configured WebDAV / Nextcloud /
     * Synology NAS / custom backup endpoint (supports optional Basic Auth or Bearer token).
     */
    suspend fun uploadJsonBackupToNetworkEndpoint(
        endpointBaseUrl: String,
        username: String,
        passwordOrToken: String,
        fileName: String,
        snapshot: OverBoltBackupSnapshot
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmedUrl = endpointBaseUrl.trim()
            require(trimmedUrl.startsWith("https://", ignoreCase = true) || trimmedUrl.startsWith("http://", ignoreCase = true)) {
                "Enter a valid http:// or https:// WebDAV / NAS backup URL first."
            }
            val targetUrl = if (trimmedUrl.endsWith(".json", ignoreCase = true)) {
                trimmedUrl
            } else {
                "${trimmedUrl.trimEnd('/')}/$fileName"
            }
            val payload = buildFullJsonBackupString(snapshot)
            val body = payload.toRequestBody("application/json; charset=utf-8".toMediaType())
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .put(body)
            val cleanUser = username.trim()
            val cleanSecret = passwordOrToken.trim()
            if (cleanUser.isNotEmpty() && cleanSecret.isNotEmpty()) {
                reqBuilder.header("Authorization", Credentials.basic(cleanUser, cleanSecret))
            } else if (cleanSecret.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $cleanSecret")
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Server returned HTTP ${resp.code} (${resp.message})")
                }
            }
            "Uploaded JSON vault backup ($fileName) to custom network endpoint!"
        }
    }

    /**
     * Feature #10: Launches an email pre-filled with a full 96-Cell Voltage Diagnostic Report,
     * checks the 2021 Bolt's 8-Year / 100,000-Mile HV Battery Warranty status, and includes
     * GM Service Bulletin guidance + Independent EV Mechanic advice!
     */
    fun launchBatteryDiagnosticEmailIntent(
        recipientEmail: String,
        odometerMiles: Double,
        cellDeltaMv: Double,
        weakestCellIndex: Int,
        aux12vVolts: Double,
        activeDtcs: List<String>,
        latestLog: BatteryHealth96CellEntity?
    ) {
        val underHvWarranty = odometerMiles < 100_000.0
        val warrantyBanner = if (underHvWarranty) {
            "WARRANTY CHECK: Odometer (${String.format(Locale.US, "%.0f", odometerMiles)} mi) is UNDER 100,000 miles. " +
                "High-Voltage BECM / 96-Cell Pack imbalance faults are 100% COVERED under the 8-Year / 100,000-Mile GM Federal EV Propulsion Warranty! Do NOT pay out-of-pocket for HV battery diagnostics."
        } else {
            "OUT-OF-WARRANTY ADVISORY: Odometer exceeds 100,000 miles. Use an independent EV/Hybrid specialist with GM GDS2 diagnostics to save 40-60% over dealership rates."
        }

        val body = buildString {
            appendLine("=== OVERBOLT OS — 2021 CHEVROLET BOLT EV DIAGNOSTIC ALERT ===")
            appendLine("Generated: ${dateFmt.format(Date())}")
            appendLine("ECU Odometer: ${String.format(Locale.US, "%.1f", odometerMiles)} miles")
            appendLine("96-Cell Voltage Delta: ${String.format(Locale.US, "%.1f", cellDeltaMv)} mV (Safe < 40 mV)")
            appendLine("Weakest Cell Group: Cell #$weakestCellIndex of 96")
            appendLine("12V Auxiliary Battery: ${String.format(Locale.US, "%.2f", aux12vVolts)} V (Healthy resting > 12.4V)")
            appendLine("Active DTC Codes: ${if (activeDtcs.isEmpty()) "None" else activeDtcs.joinToString(", ")}")
            appendLine()
            appendLine(warrantyBanner)
            appendLine()
            appendLine("SERVICE WRITER INSTRUCTIONS:")
            appendLine("- Request GM BECM Cell Voltage Balance Inspection & High-Voltage Isolation Test.")
            appendLine("- Verify 12V AGM resting load before replacing any HV modules (Bolt U0100/Shift glitches are frequently caused by a weak 12V battery).")
            if (latestLog != null && latestLog.all96CellVoltagesCsv.isNotBlank()) {
                appendLine()
                appendLine("ALL 96 CELL GROUP VOLTAGES (V):")
                appendLine(latestLog.all96CellVoltagesCsv)
            }
        }

        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(recipientEmail)}")
            putExtra(Intent.EXTRA_SUBJECT, "OverBolt OS Alert: 2021 Bolt EV Cell Delta ${cellDeltaMv.toInt()}mV / Diagnostics")
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    /**
     * Feature #10: Opens either a local map search OR a free public independent EV repair
     * directory (EV Repair Directory, EV Service Guide, or GetEVCar) using the user's chosen
     * mechanic specialty (defaults to Independent EV Mechanic).
     */
    fun launchIndependentEvMechanicSearch(
        specialty: MechanicSpecialty = MechanicSpecialty.INDEPENDENT_EV,
        provider: MechanicLookupProvider = MechanicLookupProvider.LOCAL_MAPS
    ): String {
        val targetUri = if (provider.directoryUrl != null) {
            Uri.parse(provider.directoryUrl)
        } else {
            Uri.parse("geo:0,0?q=${Uri.encode(specialty.mapsQuery)}")
        }
        val intent = Intent(Intent.ACTION_VIEW, targetUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(intent); true }.getOrDefault(false)
        if (!launched && provider.directoryUrl == null) {
            // Browser fallback if no maps app is installed
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=${Uri.encode(specialty.mapsQuery)}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(webIntent) }
        }
        return if (provider.directoryUrl != null) {
            "Opened ${provider.label} for ${specialty.shortLabel} shops."
        } else {
            "Searching local maps for: ${specialty.shortLabel}"
        }
    }

    // -------------------------------------------------------------------------------------
    // PURE-KOTLIN OOXML (.XLSX) SHEET BUILDERS
    // -------------------------------------------------------------------------------------
    private fun writeZipEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun buildSheetFromRows(rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rIdx, cols ->
            sb.append("""<row r="${rIdx + 1}">""")
            cols.forEach { cell ->
                val num = cell.toDoubleOrNull()
                if (num != null && rIdx > 0) {
                    sb.append("""<c t="n"><v>$num</v></c>""")
                } else {
                    sb.append("""<c t="inlineStr"><is><t>${xmlEscape(cell)}</t></is></c>""")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun buildTripsSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf(
                "Date", "TaxYear", "Classification", "Purpose", "StartLabel", "EndLabel",
                "StartOdo", "EndOdo", "Miles", "mi/kWh", "MPGe", "PaidElecUSD",
                "FreeWorkElecUSD", "GasPricePerGal", "GasStation", "GasSource",
                "PriusCostUSD", "IRSDeductionUSD", "NetArbitrageUSD"
            )
        )
        snapshot.trips.forEach { t ->
            rows.add(
                listOf(
                    dateFmt.format(Date(t.startTimeEpochMs)),
                    t.taxYear.toString(),
                    t.classification.name,
                    t.businessPurposeNote,
                    t.startLabel,
                    t.endLabel,
                    String.format(Locale.US, "%.2f", t.startOdometerMiles ?: 0.0),
                    String.format(Locale.US, "%.2f", t.endOdometerMiles ?: 0.0),
                    String.format(Locale.US, "%.2f", t.verifiedDistanceMiles ?: t.rawDistanceMiles),
                    String.format(Locale.US, "%.2f", t.efficiencyMiPerKwh),
                    String.format(Locale.US, "%.1f", t.equivalentMpge),
                    String.format(Locale.US, "%.2f", t.paidElectricityCostUsd),
                    String.format(Locale.US, "%.2f", t.freeWorkElectricityValueUsd),
                    String.format(Locale.US, "%.3f", t.gasReferencePricePerGal),
                    t.gasStationNameAndAddress,
                    t.gasPriceSourceCitation,
                    String.format(Locale.US, "%.2f", t.prius50MpgEquivalentCostUsd),
                    String.format(Locale.US, "%.2f", t.irsDeductionValueUsd),
                    String.format(Locale.US, "%.2f", t.netEvTaxArbitrageProfitUsd)
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun buildChargingSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf("Date", "Station", "ChargerType", "kWhAdded", "kWhWall", "IsFreeWork", "PaidUSD", "FreeSubsidyUSD", "BlendedPoolRateAfter", "Source")
        )
        snapshot.chargeSessions.forEach { c ->
            rows.add(
                listOf(
                    dateFmt.format(Date(c.startTimeEpochMs)),
                    c.stationName,
                    c.chargerType.name,
                    String.format(Locale.US, "%.2f", c.kwhAddedToPack),
                    String.format(Locale.US, "%.2f", c.kwhBilledAtWall),
                    if (c.isFreeWorkSession) "YES" else "NO",
                    String.format(Locale.US, "%.2f", c.paidCostUsd),
                    String.format(Locale.US, "%.2f", c.shadowMarketValueUsd),
                    String.format(Locale.US, "%.4f", c.resultingPoolBlendedRatePerKwh),
                    c.importSource
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun buildBatteryHealthSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf("Date", "OdometerMiles", "CapacityAh", "UsableKwh", "SOH%", "PackTempF", "Aux12V", "CellDelta_mV", "WeakestCell#", "ActiveDTCs")
        )
        snapshot.batteryLogs.forEach { b ->
            rows.add(
                listOf(
                    dateFmt.format(Date(b.timestampEpochMs)),
                    String.format(Locale.US, "%.1f", b.odometerMiles),
                    String.format(Locale.US, "%.2f", b.measuredCapacityAh),
                    String.format(Locale.US, "%.2f", b.estimatedUsableKwh),
                    String.format(Locale.US, "%.1f", b.stateOfHealthPercent),
                    String.format(Locale.US, "%.1f", b.packTempFahrenheit),
                    String.format(Locale.US, "%.2f", b.aux12vRestingVolts),
                    String.format(Locale.US, "%.1f", b.cellDeltaMillivolts),
                    b.weakestCellGroupNumber.toString(),
                    b.activeDtcFaultCodesCsv
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun buildOdometerVaultSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf("Vehicle", "TaxYear", "Date", "LogType", "OdometerMiles", "Notes")
        )
        snapshot.baseline?.let { b ->
            rows.add(
                listOf(
                    "2021 Chevrolet Bolt EV",
                    "2026",
                    dateFmt.format(Date(b.capturedDateEpochMs)),
                    "BASELINE_23K_SNAPSHOT",
                    String.format(Locale.US, "%.1f", b.ecuTotalOdometerMiles),
                    "Untouched Dash Trip: ${b.untouchedDashTripMiles} mi @ ${b.untouchedDashEfficiencyMiPerKwh} mi/kWh | Lifetime AC: ${b.becmLifetimeKwhChargedAc} kWh"
                )
            )
        }
        snapshot.odometerLogs.forEach { o ->
            rows.add(
                listOf(
                    o.vehicleName,
                    o.taxYear.toString(),
                    o.readingDate,
                    o.logType.name,
                    String.format(Locale.US, "%.1f", o.odometerMiles),
                    o.notes
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun buildFlsaShiftAuditSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf(
                "SessionID", "ShiftDate", "GeofenceSite", "RecordType", "ProfileType",
                "DeskPrepSec", "PcBootLoginSec", "LunchReloginSec", "TotalUnpaidSec",
                "HourlyRateUSD", "ShiftDiffUSD", "StraightOwedUSD", "Overtime1_5xUSD",
                "Liquidated2xUSD", "Notes"
            )
        )
        snapshot.shiftAudits.forEach { s ->
            rows.add(
                listOf(
                    s.sessionId,
                    s.shiftDate,
                    s.geofenceSite,
                    if (s.isHistoricalBackfill == 1) "HISTORICAL_BACKFILL" else "LIVE_WATCH",
                    s.pcProfileType ?: "CACHED",
                    s.deskPrepSeconds.toString(),
                    s.pcBootLoginSeconds.toString(),
                    s.lunchReloginSeconds.toString(),
                    s.totalUnpaidSeconds.toString(),
                    String.format(Locale.US, "%.2f", s.appliedHourlyRate),
                    String.format(Locale.US, "%.2f", s.appliedDiffRate),
                    String.format(Locale.US, "%.2f", s.flsaStraightOwedUsd),
                    String.format(Locale.US, "%.2f", s.flsaOvertime15xOwedUsd),
                    String.format(Locale.US, "%.2f", s.flsaLiquidated2xOwedUsd),
                    s.notes ?: ""
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun buildCustodyEvidenceSheetXml(snapshot: OverBoltBackupSnapshot): String {
        val rows = mutableListOf(
            listOf(
                "DateISO", "Year", "Quarter", "OvernightCustodian", "ResidenceTag",
                "ScheduleRegime", "SchoolTransport", "Therapy", "MedicalDental",
                "Enrichment", "ManualOverride", "SHA256_Digest", "SummaryNotes"
            )
        )
        snapshot.custodyDays.forEach { c ->
            rows.add(
                listOf(
                    c.dateIso,
                    c.year.toString(),
                    "Q${c.quarter}",
                    c.overnightCustodian,
                    c.residenceTag,
                    c.scheduleRegime,
                    if (c.hadSchoolTransport) "YES" else "NO",
                    if (c.hadTherapySession) "YES" else "NO",
                    if (c.hadMedicalDental) "YES" else "NO",
                    if (c.hadEnrichmentActivity) "YES" else "NO",
                    if (c.manualOverride) "YES" else "NO",
                    c.verificationHashSha256,
                    c.summaryNotes
                )
            )
        }
        return buildSheetFromRows(rows)
    }

    private fun contentTypesXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet3.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet4.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet5.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet6.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

    private fun rootRelsXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    internal fun workbookXml(): String = buildWorkbookXml()

    private fun workbookRelsXml() = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet3.xml"/>
  <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet4.xml"/>
  <Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet5.xml"/>
  <Relationship Id="rId6" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet6.xml"/>
</Relationships>"""

    companion object {
        val XLSX_SHEET_NAMES = listOf(
            "Trips",
            "Charging",
            "BatteryHealth",
            "OdometerVault",
            "FLSA ShiftAudit",
            "CustodyEvidence"
        )

        fun buildWorkbookXml(): String = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("\n")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
            append("\n  <sheets>\n")
            XLSX_SHEET_NAMES.forEachIndexed { idx, name ->
                val id = idx + 1
                append("""    <sheet name="$name" sheetId="$id" r:id="rId$id"/>""")
                append("\n")
            }
            append("  </sheets>\n</workbook>")
        }
    }
}
