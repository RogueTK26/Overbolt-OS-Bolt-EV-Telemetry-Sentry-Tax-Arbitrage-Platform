package com.example

import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.domain.FifoEnergyAndTaxArbitrageEngine
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.export.OverBoltExporterAndDiagnostics
import com.example.overbolt.network.WeatherFrostAndExternalApisClient
import com.example.overbolt.obd.BoltObdPidDictionary
import com.example.overbolt.obd.ScannedBleDevice
import com.example.overbolt.sentry.SocialBroadcastDispatcher
import com.example.overbolt.sentry.SocialDeliveryStatus
import com.example.overbolt.theater.CarTheaterJsBridge
import com.example.overbolt.theater.TheaterQualityMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests validating OverBolt OS canonical 2021 Bolt EV OBD-II math,
 * FIFO tax arbitrage, Driver Safety/Gig/BLE Guardian rules, Car Theater clamping,
 * Practice Test Drill social firewall, Haversine fallback, and pure-Kotlin XLSX workbook XML.
 */
class ExampleUnitTest {

    @Test
    fun `OBD Mode 22 rejects 7F negative responses and NO DATA`() {
        assertTrue(BoltObdPidDictionary.parseMode22Payload("7F 22 31", "228334").isEmpty())
        assertTrue(BoltObdPidDictionary.parseMode22Payload("7EC 03 7F 22 31", "228334").isEmpty())
        assertTrue(BoltObdPidDictionary.parseMode22Payload("NO DATA", "228334").isEmpty())
    }

    @Test
    fun `OBD Mode 22 strips ATH1 11-bit headers and ISO-TP PCI frames`() {
        val singleFrame = BoltObdPidDictionary.parseMode22Payload("7EC 04 62 83 34 B5", "228334")
        assertTrue(singleFrame.isNotEmpty())
        val soc = BoltObdPidDictionary.decodeDisplayedSocPercent(singleFrame)
        assertNotNull(soc)
        assertEquals(70.98, soc!!, 0.25)

        val lifetimeFrame = BoltObdPidDictionary.parseMode22Payload(
            "7EC 10 07 62 43 A0 00 0F 42 40",
            BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_AC
        )
        assertTrue(lifetimeFrame.isNotEmpty())
        assertEquals(1000.0, BoltObdPidDictionary.decodeLifetimeKwhMilli(lifetimeFrame)!!, 0.01)

        val fallbackFrame = BoltObdPidDictionary.parseMode22Payload(
            "62 43 C0 00 00 27 10",
            BoltObdPidDictionary.PID_LIFETIME_KWH_CHARGED_AC_ALT
        )
        assertTrue(fallbackFrame.isNotEmpty())
        assertEquals(1000.0, BoltObdPidDictionary.decodeLifetimeKwh(fallbackFrame)!!, 0.01)
    }

    @Test
    fun `Bolt EV usable pack kWh, coasting sweet spot, temp, and TPMS match spec`() {
        assertEquals(63.36, BoltObdPidDictionary.calculateTotalUsablePackKwh(180.0), 0.01)

        assertTrue(BoltObdPidDictionary.isInCoastingSweetSpot(0.8, 35.0))
        assertTrue(BoltObdPidDictionary.isInCoastingSweetSpot(-0.8, 35.0))
        assertFalse(BoltObdPidDictionary.isInCoastingSweetSpot(0.9, 35.0))
        assertFalse(BoltObdPidDictionary.isInCoastingSweetSpot(0.1, 10.0))

        // +80C (byte 120) valid under -40..+85C; +90C (byte 130) rejected
        assertEquals(80.0, BoltObdPidDictionary.decodeTempCelsius(byteArrayOf(120))!!, 0.01)
        assertNull(BoltObdPidDictionary.decodeTempCelsius(byteArrayOf(130.toByte())))

        // 38 PSI (~65 -> 260 kPa -> 37.7 PSI), 8 PSI (~14 -> 8.1 PSI) valid; 90 PSI rejected
        assertEquals(37.7, BoltObdPidDictionary.decodeTpmsPsi(byteArrayOf(65))!!, 0.2)
        assertNotNull(BoltObdPidDictionary.decodeTpmsPsi(byteArrayOf(14)))
        assertNull(BoltObdPidDictionary.decodeTpmsPsi(byteArrayOf(155.toByte())))
    }

    @Test
    fun `FIFO battery pool and IRS arbitrage compute business, medical, charity vs personal`() {
        val engine = FifoEnergyAndTaxArbitrageEngine()
        val emptyPool = FifoEnergyAndTaxArbitrageEngine.BatteryCostPoolState(0.0, 0.0, 0.0, 0.0, 0.0)
        val afterWork = engine.mixChargeSessionIntoBatteryPool(
            previousPool = emptyPool,
            kwhAddedToPack = 20.0,
            isFreeWorkChargePoint = true,
            paidSessionCostUsd = 0.0,
            homeBaselineRatePerKwh = 0.16
        )
        val afterHome = engine.mixChargeSessionIntoBatteryPool(
            previousPool = afterWork,
            kwhAddedToPack = 20.0,
            isFreeWorkChargePoint = false,
            paidSessionCostUsd = 4.00,
            homeBaselineRatePerKwh = 0.16
        )
        assertEquals(40.0, afterHome.currentStoredKwh, 0.01)
        assertEquals(0.10, afterHome.blendedPaidRatePerKwh, 0.001)
        assertEquals(50.0, afterHome.freeElectronPercentage, 0.1)

        val (bizSummary, _) = engine.evaluateTripAndDrainPool(
            poolBeforeTrip = afterHome,
            milesDriven = 40.0,
            netKwhConsumed = 10.0,
            classification = TripClassification.BUSINESS,
            activeIrsRatePerMile = 0.725,
            localGasPricePerGallon = 3.50,
            gasStationCitation = "Sample Station"
        )
        assertEquals(1.00, bizSummary.actualPaidElectricityCostUsd, 0.01)
        assertEquals(29.00, bizSummary.irsTaxDeductionUsd, 0.01)
        assertEquals(28.00, bizSummary.netEvArbitrageProfitUsd, 0.01)
        assertEquals(2.80, bizSummary.prius50MpgGasCostUsd, 0.01)

        val (medSummary, _) = engine.evaluateTripAndDrainPool(
            poolBeforeTrip = afterHome,
            milesDriven = 20.0,
            netKwhConsumed = 5.0,
            classification = TripClassification.MEDICAL,
            activeIrsRatePerMile = 0.205,
            localGasPricePerGallon = 3.50,
            gasStationCitation = "Sample Station"
        )
        assertEquals(4.10, medSummary.irsTaxDeductionUsd, 0.01)

        val (commuteSummary, _) = engine.evaluateTripAndDrainPool(
            poolBeforeTrip = afterHome,
            milesDriven = 20.0,
            netKwhConsumed = 5.0,
            classification = TripClassification.COMMUTE,
            activeIrsRatePerMile = 0.725,
            localGasPricePerGallon = 3.50,
            gasStationCitation = "Sample Station"
        )
        assertEquals(0.0, commuteSummary.irsTaxDeductionUsd, 0.001)
    }

    @Test
    fun `Gig screener and BLE Guardian RSSI bands follow canonical thresholds`() {
        val strong = OverBoltDriverSafetyAndCareEngine.evaluateGigOffer(
            payoutUsd = 15.0,
            miles = 6.0,
            minutes = 30,
            blendedElecRatePerKwh = 0.10
        )
        assertEquals("STRONG_ACCEPT", strong.verdict)

        val borderline = OverBoltDriverSafetyAndCareEngine.evaluateGigOffer(
            payoutUsd = 10.0,
            miles = 10.0,
            minutes = 35,
            blendedElecRatePerKwh = 0.10
        )
        assertEquals("BORDERLINE", borderline.verdict)

        val decline = OverBoltDriverSafetyAndCareEngine.evaluateGigOffer(
            payoutUsd = 7.0,
            miles = 10.0,
            minutes = 35,
            blendedElecRatePerKwh = 0.10
        )
        assertEquals("DECLINE", decline.verdict)

        val now = 100_000L
        assertEquals(
            "SAFE_IN_RANGE",
            OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
                discoveredDevices = listOf(ScannedBleDevice("GuardianTag", "AA:BB:CC:DD:EE:01", -70)),
                configuredTagFilter = "GuardianTag",
                nowEpochMs = now
            ).state
        )
        assertEquals(
            "WEAK_SIGNAL",
            OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
                discoveredDevices = listOf(ScannedBleDevice("GuardianTag", "AA:BB:CC:DD:EE:01", -85)),
                configuredTagFilter = "GuardianTag",
                nowEpochMs = now
            ).state
        )
        assertEquals(
            "OUT_OF_RANGE_ALERT",
            OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
                discoveredDevices = listOf(ScannedBleDevice("GuardianTag", "AA:BB:CC:DD:EE:01", -92)),
                configuredTagFilter = "GuardianTag",
                nowEpochMs = now
            ).state
        )
        assertEquals(
            "WEAK_SIGNAL",
            OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
                discoveredDevices = emptyList(),
                configuredTagFilter = "GuardianTag",
                lastSeenEpochMs = now - 10_000L,
                nowEpochMs = now
            ).state
        )
        assertEquals(
            "OUT_OF_RANGE_ALERT",
            OverBoltDriverSafetyAndCareEngine.evaluateGuardianTag(
                discoveredDevices = emptyList(),
                configuredTagFilter = "GuardianTag",
                lastSeenEpochMs = now - 15_000L,
                nowEpochMs = now
            ).state
        )
    }

    @Test
    fun `Pure-Kotlin XLSX workbook XML emits all 6 canonical tab names`() {
        assertEquals(
            listOf("Trips", "Charging", "BatteryHealth", "OdometerVault", "FLSA ShiftAudit", "CustodyEvidence"),
            OverBoltExporterAndDiagnostics.XLSX_SHEET_NAMES
        )
        val xml = OverBoltExporterAndDiagnostics.buildWorkbookXml()
        assertTrue(xml.contains("""name="Trips""""))
        assertTrue(xml.contains("""name="FLSA ShiftAudit""""))
        assertTrue(xml.contains("""name="CustodyEvidence""""))
    }

    @Test
    fun `Car Theater JS bridge strictly clamps audio gain to 100-150 percent`() {
        val lowScript = CarTheaterJsBridge.buildApplyTuningScript(0, 50, TheaterQualityMode.LOW_LAG_480P, 1.0f)
        val highScript = CarTheaterJsBridge.buildApplyTuningScript(0, 220, TheaterQualityMode.LOW_LAG_480P, 1.0f)
        assertTrue(lowScript.contains("1.0"))
        assertTrue(highScript.contains("1.5"))
        assertFalse(highScript.contains("2.2"))
    }

    @Test
    fun `Practice Test Drill firewall strictly blocks live social posting`() = runTest {
        val dispatcher = SocialBroadcastDispatcher()
        val settings = OverBoltSettings(
            trafficStopTestSendLiveSocial = true,
            socialBlueskyEnabled = true,
            socialBlueskyHandle = "sample.bsky.social",
            socialBlueskyAppPassword = "fake-test-password",
            socialWebhookEnabled = true,
            socialWebhookUrl = "https://example.invalid/webhook"
        )
        val results = dispatcher.broadcastAllEnabled(
            settings = settings,
            publicViewerUrl = "https://example.invalid/live",
            lat = 42.3314,
            lon = -83.0458,
            isTestMode = true
        )
        val bsky = results.first { it.platform == "Bluesky" }
        val hook = results.first { it.platform == "Webhook Relay" }
        assertEquals(SocialDeliveryStatus.DRY_RUN_READY, bsky.status)
        assertEquals(SocialDeliveryStatus.DRY_RUN_READY, hook.status)
        assertTrue(results.none { it.status == SocialDeliveryStatus.POSTED_LIVE })
    }

    @Test
    fun `Haversine distance helper computes accurate offline mileage`() {
        val client = WeatherFrostAndExternalApisClient()
        // ~69.05 miles per 1 degree latitude
        val miles = client.calculateHaversineMiles(
            listOf(42.0 to -83.0, 43.0 to -83.0)
        )
        assertEquals(69.09, miles, 0.25)
    }

    @Test
    fun `Geofence tags match radii, match car BT, and enforce IRS Pub 463 commute rules`() {
        val homeTag = com.example.overbolt.domain.SavedGeofenceTag(
            id = "geo_home",
            label = "Sample Residence",
            role = com.example.overbolt.domain.GeofenceTagRole.OVERNIGHT_HOME,
            latitude = 42.3000,
            longitude = -83.1000,
            radiusMeters = 90
        )
        val workTag = com.example.overbolt.domain.SavedGeofenceTag(
            id = "geo_work",
            label = "Sample Workplace",
            role = com.example.overbolt.domain.GeofenceTagRole.WORK,
            latitude = 42.4000,
            longitude = -83.2000,
            radiusMeters = 100
        )
        val clientStop = com.example.overbolt.domain.SavedGeofenceTag(
            id = "geo_client",
            label = "Sample Client Site",
            role = com.example.overbolt.domain.GeofenceTagRole.CUSTOM,
            latitude = 42.4500,
            longitude = -83.2500,
            radiusMeters = 80
        )
        val parsed = listOf(homeTag, workTag, clientStop)

        // Exact hit inside 100m of workTag vs outside all radii
        val matchedWork = com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.findMatchingGeofence(
            42.4002,
            -83.2002,
            parsed
        )
        assertNotNull(matchedWork)
        assertEquals("geo_work", matchedWork?.id)
        assertNull(
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.findMatchingGeofence(
                42.3500,
                -83.1500,
                parsed
            )
        )

        // Bluetooth car / Vgate adapter matching
        val btSettings = OverBoltSettings(
            vgateMacAddress = "AA:11:22:33:44:55",
            carBluetoothTriggerNamesCsv = "Bolt,Chevrolet,MyLink,Android-Vlink,IOS-Vlink,AAWireless"
        )
        assertTrue(
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.matchesCarOrVgateBluetooth(
                deviceName = "Chevrolet MyLink",
                macAddress = "99:88:77:66:55:44",
                settings = btSettings
            )
        )
        assertTrue(
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.matchesCarOrVgateBluetooth(
                deviceName = "",
                macAddress = "aa:11:22:33:44:55",
                settings = btSettings
            )
        )
        assertFalse(
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.matchesCarOrVgateBluetooth(
                deviceName = "Pixel Buds Pro",
                macAddress = "11:22:33:44:55:66",
                settings = btSettings
            )
        )

        // IRS Pub 463 Home Office Commuting Rules
        assertEquals(
            TripClassification.COMMUTE,
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.resolveAutoTripClassification(
                startTag = homeTag,
                endTag = workTag,
                homeOfficeQualified = false,
                fallback = TripClassification.BUSINESS
            )
        )
        assertEquals(
            TripClassification.BUSINESS,
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.resolveAutoTripClassification(
                startTag = homeTag,
                endTag = workTag,
                homeOfficeQualified = true,
                fallback = TripClassification.PERSONAL
            )
        )
        assertEquals(
            TripClassification.BUSINESS,
            com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.resolveAutoTripClassification(
                startTag = workTag,
                endTag = clientStop,
                homeOfficeQualified = false,
                fallback = TripClassification.PERSONAL
            )
        )
    }

    @Test
    fun `Geofence coordinate validation rejects Null Island and upsert deduplicates label-role pairs`() {
        assertFalse(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(0.0, 0.0))
        assertFalse(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(0.00005, -0.00004))
        assertFalse(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(Double.NaN, -83.0))
        assertFalse(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(91.5, -83.0))
        assertFalse(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(42.3, -181.0))
        assertTrue(com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.isValidCoordinate(42.3314, -83.0458))

        val initial = listOf(
            com.example.overbolt.domain.SavedGeofenceTag(
                id = "geo_work_orig",
                label = "Sample Workplace",
                role = com.example.overbolt.domain.GeofenceTagRole.WORK,
                latitude = 42.3000,
                longitude = -83.1000,
                radiusMeters = 85
            )
        )
        // Re-pinning same label (different case/whitespace) + same role updates coordinates & radius in-place without duplicating
        val repinned = com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.upsertGeofenceTag(
            existing = initial,
            newTag = com.example.overbolt.domain.SavedGeofenceTag(
                id = "geo_work_new_id",
                label = "  sample workplace ",
                role = com.example.overbolt.domain.GeofenceTagRole.WORK,
                latitude = 42.3055,
                longitude = -83.1055,
                radiusMeters = 120
            )
        )
        assertEquals(1, repinned.size)
        assertEquals("geo_work_orig", repinned.first().id)
        assertEquals("sample workplace", repinned.first().label)
        assertEquals(120, repinned.first().radiusMeters)
        assertEquals(42.3055, repinned.first().latitude, 0.0001)

        // Different role with same label appends cleanly as a separate tag
        val withCharger = com.example.overbolt.domain.AutoTripAndGeofenceCoordinator.upsertGeofenceTag(
            existing = repinned,
            newTag = com.example.overbolt.domain.SavedGeofenceTag(
                id = "geo_charger_1",
                label = "Sample Workplace",
                role = com.example.overbolt.domain.GeofenceTagRole.CHARGER,
                latitude = 42.3056,
                longitude = -83.1056,
                radiusMeters = 50
            )
        )
        assertEquals(2, withCharger.size)
    }
}

