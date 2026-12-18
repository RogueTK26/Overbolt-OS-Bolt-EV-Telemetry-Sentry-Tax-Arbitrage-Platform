package com.example.overbolt.watch

import android.content.Context
import android.util.Log
import com.example.overbolt.data.local.ShiftAuditLogEntity
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripEntity
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.domain.CustodyAndTimewarpBackfillEngine
import com.example.overbolt.obd.BoltLiveTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Snapshot of whether the vehicle has arrived at the configured work geofence (`T0`) and/or
 * plugged into a workplace ChargePoint L2 station (`T1`), ready for the Amazfit Balance 2
 * watch or in-app simulator to complete the pre-shift Timewarp audit (`T2` -> `T3` -> `T4`).
 */
data class ArmedShiftState(
    val armed: Boolean = false,
    val site: String = "WORK_SITE_PRIMARY",
    val t0ArrivedParkedUtc: Long? = null,
    val t1ChargePluggedUtc: Long? = null,
    val chargeSessionId: String? = null
)

/**
 * =========================================================================================
 * OVERBOLT OS — AMAZFIT BALANCE 2 (ZEPP OS) LOCAL LOOPBACK BRIDGE SERVER
 * =========================================================================================
 *
 * Binds STRICTLY to 127.0.0.1 (device loopback only — never exposed to Wi-Fi or the internet)
 * so the Zepp OS `app-side` companion service running inside the Zepp mobile app on the same
 * OnePlus 13 phone can fetch live 2021 Bolt EV OBD2 telemetry, classify the latest trip for
 * IRS Schedule C, trigger LILYGO ESP32-S3 remote cabin pre-heat, log FLSA pre-shift Timewarp
 * audits (`/api/watch/shift-state` & `/api/watch/shift-audit`), AND download the patched
 * `OverBoltWrist-Balance2-zpk.zip` preview package 100% offline with zero 404 errors.
 */
class OverBoltWatchBridgeServer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val telemetryProvider: () -> BoltLiveTelemetry,
    private val latestTripProvider: () -> TripEntity?,
    private val settingsProvider: () -> OverBoltSettings,
    private val onClassifyLatestTrip: (TripClassification) -> Unit,
    private val onTriggerRemoteClimate: () -> Unit,
    private val onGrantFamilyPass: (Int) -> Unit = {},
    private val onActivateTrafficStop: () -> Unit = {},
    private val onShiftAuditReceived: (ShiftAuditLogEntity) -> Unit = {}
) {
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var activePort: Int = -1

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastWatchSyncMs = MutableStateFlow(0L)
    val lastWatchSyncMs: StateFlow<Long> = _lastWatchSyncMs.asStateFlow()

    private val _armedShiftState = MutableStateFlow(ArmedShiftState())
    val armedShiftState: StateFlow<ArmedShiftState> = _armedShiftState.asStateFlow()

    /**
     * Called when the Bolt EV shifts into Park inside the configured workplace geofence (or
     * manually armed from the app/simulator). Stamps `T0` so the watch automatically prompts
     * the pre-shift desk-search audit.
     */
    fun armWorkShiftOnGeofenceArrival(
        site: String = settingsProvider().workGeofenceSiteLabel,
        t0Utc: Long = System.currentTimeMillis()
    ) {
        _armedShiftState.value = ArmedShiftState(
            armed = true,
            site = site.ifBlank { "WORK_SITE_PRIMARY" },
            t0ArrivedParkedUtc = t0Utc,
            t1ChargePluggedUtc = null,
            chargeSessionId = null
        )
    }

    /**
     * Stamps `T1` when the 2021 Bolt EV plugs into a workplace ChargePoint L2 stall, creating
     * an independent hardware timestamp anchoring arrival before walking to the workstation.
     */
    fun recordWorkChargePlugIn(
        t1Utc: Long = System.currentTimeMillis(),
        chargeSessionId: String? = null
    ) {
        val current = _armedShiftState.value
        _armedShiftState.value = current.copy(
            armed = true,
            site = current.site.ifBlank { settingsProvider().workGeofenceSiteLabel },
            t0ArrivedParkedUtc = current.t0ArrivedParkedUtc ?: t1Utc,
            t1ChargePluggedUtc = t1Utc,
            chargeSessionId = chargeSessionId ?: current.chargeSessionId
        )
    }

    /**
     * Clears the active armed shift state after a completed watch/simulator audit is persisted.
     */
    fun clearArmedWorkShift() {
        _armedShiftState.value = ArmedShiftState(
            armed = false,
            site = settingsProvider().workGeofenceSiteLabel
        )
    }

    fun hasBundledWatchZpk(): Boolean {
        return runCatching {
            context.assets.list("")?.contains(WATCH_ZPK_ASSET_NAME) == true
        }.getOrDefault(false)
    }

    fun start(port: Int) {
        val safePort = port.coerceIn(1024, 65535)
        if (_isRunning.value && activePort == safePort) return
        stop()

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                // Strictly bind to loopback 127.0.0.1 so only local apps on this phone can connect
                val loopback = InetAddress.getByName("127.0.0.1")
                val socket = ServerSocket(safePort, 16, loopback)
                serverSocket = socket
                activePort = safePort
                _isRunning.value = true
                Log.i(TAG, "Amazfit Balance 2 Watch Bridge listening on 127.0.0.1:$safePort")

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) {
                        handleClient(client)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Watch Bridge server stopped/error on port $safePort: ${e.message}")
            } finally {
                _isRunning.value = false
                activePort = -1
            }
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        _isRunning.value = false
        activePort = -1
    }

    private fun handleClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 5000
            val input = BufferedInputStream(sock.getInputStream())
            val rawRequest = readHttpRequest(input) ?: return

            val headerEnd = rawRequest.indexOf("\r\n\r\n")
            val headerPart = if (headerEnd >= 0) rawRequest.substring(0, headerEnd) else rawRequest
            val bodyPart = if (headerEnd >= 0) rawRequest.substring(headerEnd + 4) else ""

            val lines = headerPart.split("\r\n")
            val requestLine = lines.firstOrNull()?.split(" ") ?: return
            if (requestLine.size < 2) {
                sendJson(sock, 400, "Bad Request", JSONObject().put("error", "Malformed request"))
                return
            }

            val method = requestLine[0].uppercase(Locale.US)
            val fullTarget = requestLine[1]
            val path = fullTarget.substringBefore("?")
            val queryString = fullTarget.substringAfter("?", "")

            // Serve bundled Zepp OS 5 preview .zpk binary BEFORE token auth because Zepp App's
            // built-in OkHttp QR downloader cannot send custom X-OverBolt-Watch-Token headers.
            if ((method == "GET" || method == "HEAD") && path == "/$WATCH_ZPK_ASSET_NAME") {
                serveBundledAsset(
                    socket = sock,
                    assetName = WATCH_ZPK_ASSET_NAME,
                    contentType = "application/zip",
                    headOnly = (method == "HEAD"),
                    attachmentName = WATCH_ZPK_ASSET_NAME
                )
                return
            }
            if ((method == "GET" || method == "HEAD") && path == "/$WATCH_LOCAL_QR_ASSET_NAME") {
                serveBundledAsset(
                    socket = sock,
                    assetName = WATCH_LOCAL_QR_ASSET_NAME,
                    contentType = "image/png",
                    headOnly = (method == "HEAD"),
                    attachmentName = null
                )
                return
            }

            val headers = mutableMapOf<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    headers[lines[i].substring(0, idx).trim().lowercase(Locale.US)] =
                        lines[i].substring(idx + 1).trim()
                }
            }

            // Optional local shared-secret verification using constant-time digest equality
            val expectedToken = settingsProvider().watchBridgeToken.trim()
            if (expectedToken.isNotEmpty()) {
                val provided = headers["x-overbolt-watch-token"].orEmpty()
                if (!constantTimeEquals(expectedToken, provided)) {
                    sendJson(
                        sock,
                        401,
                        "Unauthorized",
                        JSONObject().put("ok", false).put("error", "Invalid X-OverBolt-Watch-Token")
                    )
                    return
                }
            }

            _lastWatchSyncMs.value = System.currentTimeMillis()

            when {
                method == "GET" && (path == "/api/watch/status" || path == "/watch/status" || path == "/status") -> {
                    sendJson(sock, 200, "OK", buildStatusJson())
                }

                method == "POST" && (path == "/api/watch/classify" || path == "/watch/classify" || path == "/watch/trip-tag" || path == "/api/watch/trip-tag") -> {
                    val queryTag = Regex("(?:^|&)(?:type|tag|classification)=([A-Za-z_]+)")
                        .find(queryString)?.groupValues?.get(1)
                    val requestedTag = runCatching {
                        val obj = JSONObject(bodyPart.ifBlank { "{}" })
                        obj.optString("classification")
                            .ifBlank { obj.optString("tag") }
                            .ifBlank { queryTag ?: "BUSINESS" }
                    }.getOrDefault(queryTag ?: "BUSINESS").uppercase(Locale.US)

                    val classification = when (requestedTag) {
                        "BUSINESS" -> TripClassification.BUSINESS
                        "COMMUTE" -> TripClassification.COMMUTE
                        "MEDICAL" -> TripClassification.MEDICAL
                        "CHARITY" -> TripClassification.CHARITY
                        else -> TripClassification.PERSONAL
                    }
                    val latest = latestTripProvider()
                    if (latest == null) {
                        sendJson(
                            sock,
                            404,
                            "Not Found",
                            JSONObject().put("ok", false).put("message", "No logged trip yet to classify")
                        )
                    } else {
                        onClassifyLatestTrip(classification)
                        sendJson(
                            sock,
                            200,
                            "OK",
                            JSONObject()
                                .put("ok", true)
                                .put("tripId", latest.id)
                                .put("classification", classification.name)
                                .put("message", "Marked latest trip as ${classification.name}")
                        )
                    }
                }

                method == "POST" && (path == "/api/watch/remote-climate" || path == "/watch/remote-climate") -> {
                    onTriggerRemoteClimate()
                    sendJson(
                        sock,
                        200,
                        "OK",
                        JSONObject()
                            .put("ok", true)
                            .put("message", "Dispatched Remote Climate Start via ESP32-S3 Bridge")
                    )
                }

                method == "POST" && (path == "/api/watch/family-pass" || path == "/watch/family-pass") -> {
                    val queryMin = Regex("(?:^|&)min=(\\d+)").find(queryString)?.groupValues?.get(1)?.toIntOrNull()
                    val mins = runCatching {
                        val obj = JSONObject(bodyPart.ifBlank { "{}" })
                        if (obj.has("minutes")) obj.optInt("minutes", 10) else (queryMin ?: 10)
                    }.getOrDefault(queryMin ?: 10).coerceIn(1, 60)
                    onGrantFamilyPass(mins)
                    sendJson(
                        sock,
                        200,
                        "OK",
                        JSONObject()
                            .put("ok", true)
                            .put("minutes", mins)
                            .put("message", "Family Pass active for ${mins}m")
                    )
                }

                method == "POST" && (path == "/api/watch/traffic-stop" || path == "/watch/traffic-stop") -> {
                    // Activate-only from watch: stopping strictly requires Primary Phone Biometric unlock!
                    onActivateTrafficStop()
                    sendJson(
                        sock,
                        200,
                        "OK",
                        JSONObject()
                            .put("ok", true)
                            .put("trafficStopActive", true)
                            .put("message", "Traffic Stop Mode ACTIVATED (stop on primary phone only)")
                    )
                }

                method == "GET" && (path == "/api/watch/shift-state" || path == "/watch/shift-state") -> {
                    val armed = _armedShiftState.value
                    sendJson(
                        sock,
                        200,
                        "OK",
                        JSONObject().apply {
                            put("ok", true)
                            put("armShift", armed.armed)
                            put("site", armed.site)
                            put("t0Utc", armed.t0ArrivedParkedUtc ?: JSONObject.NULL)
                            put("t1Utc", armed.t1ChargePluggedUtc ?: JSONObject.NULL)
                            put("chargeSessionId", armed.chargeSessionId ?: JSONObject.NULL)
                        }
                    )
                }

                method == "POST" && (path == "/api/watch/shift-audit" || path == "/watch/shift-audit") -> {
                    val json = runCatching { JSONObject(bodyPart.ifBlank { "{}" }) }.getOrNull()
                    if (json == null) {
                        sendJson(sock, 400, "Bad Request", JSONObject().put("ok", false).put("error", "Invalid JSON body"))
                    } else {
                        val s = settingsProvider()
                        val armed = _armedShiftState.value
                        val nowMs = System.currentTimeMillis()
                        val t2 = json.optLong("t2Utc", nowMs).takeIf { it > 0L } ?: nowMs
                        val t3 = json.optLong("t3Utc", nowMs).takeIf { it > 0L } ?: nowMs
                        val t4 = json.optLong("t4Utc", nowMs).takeIf { it > 0L } ?: nowMs
                        val t0 = json.optLong("t0Utc", 0L).takeIf { it > 0L } ?: armed.t0ArrivedParkedUtc
                        val t1 = json.optLong("t1Utc", 0L).takeIf { it > 0L } ?: armed.t1ChargePluggedUtc
                        val t5 = json.optLong("t5Utc", 0L).takeIf { it > 0L }
                        val t6 = json.optLong("t6Utc", 0L).takeIf { it > 0L }

                        val deskSec = json.optInt("deskPrepSec", ((t3 - t2) / 1000L).toInt().coerceAtLeast(0))
                        val bootSec = json.optInt("pcBootSec", ((t4 - t3) / 1000L).toInt().coerceAtLeast(0))
                        val lunchSec = if (t5 != null && t6 != null && t6 > t5) {
                            ((t6 - t5) / 1000L).toInt()
                        } else {
                            json.optInt("lunchReloginSec", 0).coerceAtLeast(0)
                        }
                        val totalUnpaidSec = json.optInt("totalUnpaidSec", deskSec + bootSec + lunchSec)
                            .coerceAtLeast(deskSec + bootSec + lunchSec)

                        val shiftDate = json.optString("shiftDate", "").ifBlank {
                            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(t2))
                        }
                        val sessionId = json.optString("sessionId", "").ifBlank { "watch_shift_$t2" }
                        val site = json.optString("site", "").ifBlank { armed.site.ifBlank { s.workGeofenceSiteLabel } }
                        val profileType = json.optString("pcProfileType", "CACHED").uppercase(Locale.US)

                        val rawEntity = ShiftAuditLogEntity(
                            sessionId = sessionId,
                            shiftDate = shiftDate,
                            geofenceSite = site,
                            t0ArrivedParkedUtc = t0,
                            t1ChargePluggedUtc = t1,
                            chargeSessionId = json.optString("chargeSessionId", "").ifBlank { armed.chargeSessionId },
                            t2DeskSearchStartUtc = t2,
                            t3PcLoginStartUtc = t3,
                            pcProfileType = profileType,
                            t4TimewarpPaidUtc = t4,
                            t5LunchOrCrashStartUtc = t5,
                            t6LunchOrCrashPaidUtc = t6,
                            deskPrepSeconds = deskSec,
                            pcBootLoginSeconds = bootSec,
                            lunchReloginSeconds = lunchSec,
                            totalUnpaidSeconds = totalUnpaidSec,
                            isHistoricalBackfill = 0,
                            appliedHourlyRate = s.flsaBaseHourlyRateUsd,
                            appliedDiffRate = s.flsaShiftDiffRateUsd,
                            notes = json.optString("notes", "").ifBlank { "Captured live from Amazfit Balance 2" },
                            syncStatus = "SYNCED"
                        )
                        val enriched = CustodyAndTimewarpBackfillEngine.enrichShiftWithFlsaMath(
                            raw = rawEntity,
                            baseHourlyRate = s.flsaBaseHourlyRateUsd,
                            shiftDiffRate = s.flsaShiftDiffRateUsd
                        )
                        onShiftAuditReceived(enriched)
                        clearArmedWorkShift()

                        sendJson(
                            sock,
                            200,
                            "OK",
                            JSONObject().apply {
                                put("ok", true)
                                put("sessionId", enriched.sessionId)
                                put("totalUnpaidSec", enriched.totalUnpaidSeconds)
                                put("flsaStraightUsd", enriched.flsaStraightOwedUsd)
                                put("flsaOvertime15xUsd", enriched.flsaOvertime15xOwedUsd)
                                put("flsaLiquidated2xUsd", enriched.flsaLiquidated2xOwedUsd)
                                put("message", "Shift audit saved to Room (${enriched.totalUnpaidSeconds}s unpaid)")
                            }
                        )
                    }
                }

                else -> {
                    sendJson(
                        sock,
                        404,
                        "Not Found",
                        JSONObject().put("ok", false).put("error", "Unknown endpoint: $path")
                    )
                }
            }
        }
    }

    private fun buildStatusJson(): JSONObject {
        val t = telemetryProvider()
        val s = settingsProvider()
        val trip = latestTripProvider()

        val soc = if (t.displayedSocPercent > 0.1) t.displayedSocPercent else 0.0
        val dcfcCliffStage = when {
            !t.isDcfcActive -> 0
            soc >= 68.0 -> 2
            soc >= 55.0 -> 1
            else -> 0
        }
        val stationLabel = when {
            t.isDcfcActive -> "DCFC Fast Charge"
            t.isChargerPluggedIn -> "Level 2 Charging"
            t.isTripActive -> "Driving (${String.format(Locale.US, "%.0f", t.speedMph)} mph)"
            t.connectionState.name.contains("CONNECTED") -> "Connected • Parked"
            else -> "OBD Standby"
        }
        val blendedRate = if (s.poolCurrentKwh > 0.01) s.poolPaidDollars / s.poolCurrentKwh else 0.0

        return JSONObject().apply {
            put("ok", true)
            put("vehicle", "2021 Chevrolet Bolt EV")
            put("connected", t.connectionState == com.example.overbolt.obd.ObdConnectionState.CONNECTED_LIVE_CAN || t.connectionState == com.example.overbolt.obd.ObdConnectionState.BENCH_SAFETY_SIMULATION)
            put("isSimulation", t.connectionState == com.example.overbolt.obd.ObdConnectionState.BENCH_SAFETY_SIMULATION)
            put("socPercent", round1(soc))
            put("rawHdSocPercent", round1(t.rawHdSocPercent))
            put("remainingKwh", round1(t.remainingKwh))
            put("instantPowerKw", round1(t.instantPowerKw))
            put("isCharging", t.isChargerPluggedIn || t.isDcfcActive)
            put("isDcfcActive", t.isDcfcActive)
            put("dcfcCliffStage", dcfcCliffStage)
            put("stationLabel", stationLabel)
            put("speedMph", round1(t.speedMph))
            put("packTempF", round1(t.packTempFahrenheit))
            put("aux12vVolts", round2(t.aux12vVolts))
            put("cellDeltaMv", round1(t.cellDeltaMillivolts))
            put("poolFreePercent", round1(s.poolFreePercent))
            put("poolBlendedRate", round3(blendedRate))
            put("sentryArmed", s.sentryArmed)
            put("familyPassRemainingMin", com.example.overbolt.sentry.SentrySensorAndGuardMonitor.familyPassRemainingMinutes(s))
            put("trafficStopActive", s.trafficStopActive)
            put("trafficStopIsTestMode", s.trafficStopIsTestMode)
            put("highBandwidthModeEnabled", s.highBandwidthModeEnabled)
            put("armShift", _armedShiftState.value.armed)
            put("workSite", _armedShiftState.value.site.ifBlank { s.workGeofenceSiteLabel })
            if (trip != null) {
                put("hasLastTrip", true)
                put("lastTripId", trip.id)
                put("lastTripMiles", round1(trip.verifiedDistanceMiles ?: trip.rawDistanceMiles))
                put("lastTripEfficiency", round2(trip.efficiencyMiPerKwh))
                put("lastTripClassification", trip.classification.name)
                put("lastTripIrsUsd", round2(trip.irsDeductionValueUsd))
                put("lastTripPriusSavingsUsd", round2(trip.prius50MpgEquivalentCostUsd - trip.paidElectricityCostUsd))
            } else {
                put("hasLastTrip", false)
            }
            put("updatedAtMs", System.currentTimeMillis())
        }
    }

    private fun readHttpRequest(input: BufferedInputStream): String? {
        val buffer = ByteArray(8192)
        var total = 0
        while (total < buffer.size) {
            val read = input.read(buffer, total, buffer.size - total)
            if (read <= 0) break
            total += read
            val current = String(buffer, 0, total, StandardCharsets.UTF_8)
            val headerEnd = current.indexOf("\r\n\r\n")
            if (headerEnd >= 0) {
                val headers = current.substring(0, headerEnd)
                val contentLength = headers.lines()
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")
                    ?.trim()
                    ?.toIntOrNull()
                    ?.coerceIn(0, 4096) ?: 0
                val bodyLen = total - (headerEnd + 4)
                if (bodyLen >= contentLength) {
                    return current
                }
            }
        }
        return if (total > 0) String(buffer, 0, total, StandardCharsets.UTF_8) else null
    }

    private fun serveBundledAsset(
        socket: Socket,
        assetName: String,
        contentType: String,
        headOnly: Boolean,
        attachmentName: String?
    ) {
        val bytes = runCatching {
            context.assets.open(assetName).use { it.readBytes() }
        }.getOrNull()

        if (bytes == null) {
            sendJson(
                socket,
                404,
                "Not Found",
                JSONObject()
                    .put("ok", false)
                    .put("error", "$assetName is not bundled in this APK. Build via GitHub Actions or run 'npm run build:qr' in watch/amazfit-balance-2/.")
            )
            return
        }

        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        writer.write("HTTP/1.1 200 OK\r\n")
        writer.write("Content-Type: $contentType\r\n")
        if (!attachmentName.isNullOrBlank()) {
            writer.write("Content-Disposition: attachment; filename=\"$attachmentName\"\r\n")
        }
        writer.write("Content-Length: ${bytes.size}\r\n")
        writer.write("Cache-Control: no-store\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.flush()
        if (!headOnly) {
            socket.getOutputStream().write(bytes)
            socket.getOutputStream().flush()
        }
    }

    private fun sendJson(socket: Socket, statusCode: Int, statusText: String, payload: JSONObject) {
        val bodyBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        writer.write("HTTP/1.1 $statusCode $statusText\r\n")
        writer.write("Content-Type: application/json; charset=utf-8\r\n")
        writer.write("Content-Length: ${bodyBytes.size}\r\n")
        writer.write("Cache-Control: no-store\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.flush()
        socket.getOutputStream().write(bodyBytes)
        socket.getOutputStream().flush()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(
            a.toByteArray(StandardCharsets.UTF_8),
            b.toByteArray(StandardCharsets.UTF_8)
        )
    }

    private fun round1(v: Double): Double = Math.round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = Math.round(v * 100.0) / 100.0
    private fun round3(v: Double): Double = Math.round(v * 1000.0) / 1000.0

    companion object {
        private const val TAG = "OverBoltWatchBridge"
        const val WATCH_ZPK_ASSET_NAME = "OverBoltWrist-Balance2-zpk.zip"
        const val WATCH_LOCAL_QR_ASSET_NAME = "balance2-local-phone-qr.png"
    }
}
