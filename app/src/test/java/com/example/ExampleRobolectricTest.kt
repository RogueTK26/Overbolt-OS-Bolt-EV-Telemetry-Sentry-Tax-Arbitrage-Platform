package com.example

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.overbolt.data.local.OverBoltDatabase
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripEntity
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.data.repository.OverBoltBackupSnapshot
import com.example.overbolt.export.OverBoltExporterAndDiagnostics
import com.example.overbolt.obd.BoltLiveTelemetry
import com.example.overbolt.watch.OverBoltWatchBridgeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36]) // Keep pinned to 36; Robolectric 4.16.1 does not support API 37
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("OverBolt OS", context.getString(R.string.app_name))
    }

    @Test
    fun `Room migrations 2-to-3 and 3-to-4 preserve trips and fix 2022 and 2026 IRS rules`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        val factory = FrameworkSQLiteOpenHelperFactory()
        val helper = factory.create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `trips` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `startTimeEpochMs` INTEGER NOT NULL,
                                `endTimeEpochMs` INTEGER NOT NULL,
                                `distanceMiles` REAL NOT NULL,
                                `classification` TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE `tax_rules` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `taxYear` INTEGER NOT NULL,
                                `effectiveStartDate` TEXT NOT NULL,
                                `effectiveEndDate` TEXT NOT NULL,
                                `businessRatePerMile` REAL NOT NULL,
                                `medicalMovingRatePerMile` REAL NOT NULL,
                                `charityRatePerMile` REAL NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL("INSERT INTO `trips` (`startTimeEpochMs`, `endTimeEpochMs`, `distanceMiles`, `classification`) VALUES (1000, 2000, 12.5, 'BUSINESS')")
                        db.execSQL("INSERT INTO `tax_rules` (`taxYear`, `effectiveStartDate`, `effectiveEndDate`, `businessRatePerMile`, `medicalMovingRatePerMile`, `charityRatePerMile`) VALUES (2026, '2026-01-01', '2026-12-31', 0.725, 0.21, 0.14)")
                        db.execSQL("INSERT INTO `tax_rules` (`taxYear`, `effectiveStartDate`, `effectiveEndDate`, `businessRatePerMile`, `medicalMovingRatePerMile`, `charityRatePerMile`) VALUES (2022, '2022-07-01', '2022-12-31', 0.625, 0.22, 0.14)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        try {
            val db = helper.writableDatabase
            OverBoltDatabase.MIGRATION_2_3.migrate(db)
            OverBoltDatabase.MIGRATION_3_4.migrate(db)

            // Verify v2 trip survived with v4 MileAudit Pro default columns
            db.query("SELECT distanceMiles, gracePeriodMinutes, ocrMatchBufferMinutes, homeOfficeQualified FROM trips").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(12.5, c.getDouble(0), 0.001)
                assertEquals(5, c.getInt(1))
                assertEquals(45, c.getInt(2))
                assertEquals(0, c.getInt(3))
            }

            // Verify 2026 medical updated to 0.205
            db.query("SELECT medicalMovingRatePerMile FROM tax_rules WHERE taxYear = 2026").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0.205, c.getDouble(0), 0.0001)
            }

            // Verify 2022 H1 ($0.585) inserted without clobbering 2022 H2 ($0.625)
            db.query("SELECT businessRatePerMile FROM tax_rules WHERE taxYear = 2022 AND effectiveStartDate = '2022-01-01'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0.585, c.getDouble(0), 0.0001)
            }

            // Verify v3 tables exist
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('shift_audit_logs', 'custody_day_records')").use { c ->
                assertEquals(2, c.count)
            }
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `In-memory Room database seeds 5 generic jobs and split-year IRS rates`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, OverBoltDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            OverBoltDatabase.seedReferenceTablesIfEmpty(db)
            val jobs = db.dao().getAllJobsOnce()
            assertEquals(5, jobs.size)
            assertEquals(
                listOf("Primary W-2 Commute", "Instacart", "DoorDash", "Amazon Flex", "Personal"),
                jobs.map { it.name }
            )
            assertEquals(0.585, db.dao().getTaxRuleForDate("2022-03-15")!!.businessRatePerMile, 0.0001)
            assertEquals(0.625, db.dao().getTaxRuleForDate("2022-09-15")!!.businessRatePerMile, 0.0001)
            assertEquals(0.725, db.dao().getTaxRuleForDate("2026-06-01")!!.businessRatePerMile, 0.0001)
            assertEquals(0.205, db.dao().getTaxRuleForDate("2026-06-01")!!.medicalMovingRatePerMile, 0.0001)
        } finally {
            db.close()
        }
    }

    @Test
    fun `Pure-Kotlin XLSX and WAL SQLite exporters write valid artifacts`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exporter = OverBoltExporterAndDiagnostics(context)

        val xlsxFile = File(context.cacheDir, "test_schedule_c.xlsx")
        val snapshot = OverBoltBackupSnapshot(
            trips = listOf(
                TripEntity(
                    jobId = null,
                    taxYear = 2026,
                    startTimeEpochMs = 1_700_000_000_000L,
                    endTimeEpochMs = 1_700_000_900_000L,
                    startLat = 42.3314,
                    startLng = -83.0458,
                    endLat = 42.4000,
                    endLng = -83.1000,
                    startLabel = "Start Hub",
                    endLabel = "Delivery Stop",
                    startOdometerMiles = 23000.0,
                    endOdometerMiles = 23014.2,
                    rawDistanceMiles = 14.2,
                    verifiedDistanceMiles = 14.2,
                    classification = TripClassification.BUSINESS,
                    businessPurposeNote = "Sample delivery batch",
                    gracePeriodMinutes = 5,
                    ocrMatchBufferMinutes = 45,
                    homeOfficeQualified = false
                )
            ),
            chargeSessions = emptyList(),
            chargerStations = emptyList(),
            touRates = emptyList(),
            batteryLogs = emptyList(),
            odometerLogs = emptyList(),
            taxRules = emptyList(),
            baseline = null
        )
        val xlsxRes = exporter.exportScheduleCXlsx(Uri.fromFile(xlsxFile), snapshot)
        assertTrue("Expected XLSX success, got: $xlsxRes", xlsxRes.isSuccess)

        val zipEntries = mutableSetOf<String>()
        var workbookXmlContent = ""
        ZipInputStream(xlsxFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                zipEntries.add(entry.name)
                if (entry.name == "xl/workbook.xml") {
                    workbookXmlContent = zis.readBytes().decodeToString()
                }
                entry = zis.nextEntry
            }
        }
        assertTrue(zipEntries.contains("xl/worksheets/sheet1.xml"))
        assertTrue(zipEntries.contains("xl/worksheets/sheet6.xml"))
        assertTrue(workbookXmlContent.contains("FLSA ShiftAudit"))
        xlsxFile.delete()

        // Verify WAL-checkpointed raw SQLite backup export
        val dbName = "overbolt_os.db"
        val db = Room.databaseBuilder(context, OverBoltDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val backupFile = File(context.cacheDir, "test_backup.db")
        try {
            OverBoltDatabase.seedReferenceTablesIfEmpty(db)
            val dbRes = exporter.exportSqliteDatabaseBackup(Uri.fromFile(backupFile), db)
            assertTrue("Expected SQLite backup success, got: $dbRes", dbRes.isSuccess)
            val header = backupFile.readBytes().take(16).toByteArray().decodeToString()
            assertTrue("Missing SQLite header: $header", header.startsWith("SQLite format 3"))
        } finally {
            db.close()
            backupFile.delete()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `Watch loopback server handles canonical watch routes with token auth`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val port = 18765
        val token = "unit-test-watch-token"
        var lastClassified: TripClassification? = null
        var grantedFamilyMinutes = 0
        var trafficStopTriggered = false

        val sampleTrip = TripEntity(
            id = 42L,
            jobId = null,
            taxYear = 2026,
            startTimeEpochMs = 1_700_000_000_000L,
            endTimeEpochMs = 1_700_000_600_000L,
            startLat = 42.33,
            startLng = -83.04,
            endLat = 42.35,
            endLng = -83.06,
            startLabel = "Origin",
            endLabel = "Destination",
            startOdometerMiles = 23000.0,
            endOdometerMiles = 23005.0,
            rawDistanceMiles = 5.0,
            verifiedDistanceMiles = 5.0,
            classification = TripClassification.BUSINESS,
            businessPurposeNote = "Watch test"
        )
        val server = OverBoltWatchBridgeServer(
            context = context,
            scope = scope,
            telemetryProvider = { BoltLiveTelemetry(displayedSocPercent = 78.0, speedMph = 0.0) },
            latestTripProvider = { sampleTrip },
            settingsProvider = { OverBoltSettings(watchBridgeEnabled = true, watchBridgePort = port, watchBridgeToken = token) },
            onClassifyLatestTrip = { lastClassified = it },
            onTriggerRemoteClimate = {},
            onGrantFamilyPass = { grantedFamilyMinutes = it },
            onActivateTrafficStop = { trafficStopTriggered = true }
        )

        server.start(port)
        try {
            // Allow loopback ServerSocket accept loop a brief moment to bind
            Thread.sleep(150)

            fun call(method: String, path: String, body: String? = null): Pair<Int, String> {
                val conn = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 2000
                    readTimeout = 2000
                    setRequestProperty("X-OverBolt-Watch-Token", token)
                    if (body != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                        outputStream.use { it.write(body.toByteArray()) }
                    }
                }
                val code = conn.responseCode
                val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                conn.disconnect()
                return code to resp
            }

            val (statusCode, statusBody) = call("GET", "/watch/status")
            assertEquals(200, statusCode)
            assertTrue(statusBody.contains("78"))

            val (tagCode, _) = call("POST", "/watch/trip-tag?type=MEDICAL", "")
            assertEquals(200, tagCode)
            assertEquals(TripClassification.MEDICAL, lastClassified)

            val (fpCode, _) = call("POST", "/watch/family-pass?min=10", "")
            assertEquals(200, fpCode)
            assertEquals(10, grantedFamilyMinutes)

            val (tsCode, _) = call("POST", "/watch/traffic-stop", "")
            assertEquals(200, tsCode)
            assertTrue(trafficStopTriggered)
        } finally {
            server.stop()
            scope.cancel()
        }
    }
}
