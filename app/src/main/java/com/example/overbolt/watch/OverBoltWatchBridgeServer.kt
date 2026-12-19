package com.example.overbolt.watch

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.example.overbolt.data.local.ShiftAuditLogEntity
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripEntity
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.domain.CustodyAndTimewarpBackfillEngine
import com.example.overbolt.obd.BoltLiveTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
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
 * Individual verified watch packet or simulator command receipt displayed on the Trips screen
 * Watch Connectivity & Data Receipt confirmation card. Never stores auth tokens.
 */
data class WatchReceiptEntry(
    val timestampEpochMs: Long,
    val source: String,       // "ZEPP_HTTP", "LOOPBACK_PING", "WATCH_SIMULATOR"
    val method: String,
    val endpoint: String,
    val statusCode: Int,
    val summary: String
)

/**
 * Live diagnostic snapshot of the local loopback Amazfit Balance 2 Watch Bridge (`127.0.0.1`).
 */
data class WatchConnectivityStatus(
    val isRunning: Boolean = false,
    val port: Int = 8765,
    val tokenConfigured: Boolean = false,
    val totalPacketsReceived: Int = 0,
    val totalCommandsReceived: Int = 0,
    val authFailuresCount: Int = 0,
    val lastPacketEpochMs: Long = 0L,
    val lastLatencyMs: Long? = null,
    val lastSource: String = "NONE",
    val lastEndpoint: String = "--",
    val lastPayloadSummary: String = "No watch data received yet",
    val connectedWatchVersionCode: Int? = null,
    val connectedWatchVersionName: String? = null,
    val bundledWatchVersionCode: Int? = null,
    val bundledWatchVersionName: String? = null,
    val isWatchUpdateAvailable: Boolean = false,
    val recentReceipts: List<WatchReceiptEntry> = emptyList()
)

data class BundledWatchBuildInfo(
    val versionCode: Int,
    val versionName: String,
    val displayName: String,
    val builtAtUtc: String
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
    private val receiptLock = Any()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastWatchSyncMs = MutableStateFlow(0L)
    val lastWatchSyncMs: StateFlow<Long> = _lastWatchSyncMs.asStateFlow()

    private val _armedShiftState = MutableStateFlow(ArmedShiftState())
    val armedShiftState: StateFlow<ArmedShiftState> = _armedShiftState.asStateFlow()

    private val cachedBundledWatchInfo: BundledWatchBuildInfo? by lazy { readBundledWatchBuildInfo() }

    private val _receiptStatus = MutableStateFlow(
        WatchConnectivityStatus(
            bundledWatchVersionCode = cachedBundledWatchInfo?.versionCode,
            bundledWatchVersionName = cachedBundledWatchInfo?.displayName ?: cachedBundledWatchInfo?.versionName
        )
    )
    val receiptStatus: StateFlow<WatchConnectivityStatus> = _receiptStatus.asStateFlow()

    fun getBundledWatchBuildInfo(): BundledWatchBuildInfo? = cachedBundledWatchInfo

    private fun readBundledWatchBuildInfo(): BundledWatchBuildInfo? {
        return runCatching {
            val raw = context.assets.open(WATCH_BUILD_INFO_ASSET_NAME)
                .bufferedReader(StandardCharsets.UTF_8)
                .use { it.readText() }
            val json = JSONObject(raw)
            val code = json.optInt("versionCode", 0)
            val name = json.optString("versionName", "")
            if (code <= 0 && name.isBlank()) null
            else BundledWatchBuildInfo(
                versionCode = code,
                versionName = name,
                displayName = json.optString("displayName", name).ifBlank { name },
                builtAtUtc = json.optString("builtAtUtc", "local")
            )
        }.getOrNull()
    }

    /**
     * Called when the Bolt EV shifts into Park inside the configured workplace geofence (or
     * manually armed from the app/simulator). Stamps `T0` so the watch automatically prompts
     * the pre-shift desk-search audit.
     */
    fun armWorkShiftOnGeofenceArrival(
        site: String = settingsProvider().workGeofenceSiteLabel,
        t0Utc: Long = System.currentTimeMillis()
    ) {
        val cleanSite = site.ifBlank { "WORK_SITE_PRIMARY" }
        _armedShiftState.value = ArmedShiftState(
            armed = true,
            site = cleanSite,
            t0ArrivedParkedUtc = t0Utc,
            t1ChargePluggedUtc = null,
            chargeSessionId = null
        )
        recordExternalReceipt(
            source = "GEOFENCE_ARM",
            method = "EVENT",
            endpoint = "/api/watch/shift-state",
            statusCode = 200,
            isCommand = false,
            summary = "T0 armed for $cleanSite"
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
        val cleanSite = current.site.ifBlank { settingsProvider().workGeofenceSiteLabel }
        _armedShiftState.value = current.copy(
            armed = true,
            site = cleanSite,
            t0ArrivedParkedUtc = current.t0ArrivedParkedUtc ?: t1Utc,
            t1ChargePluggedUtc = t1Utc,
            chargeSessionId = chargeSessionId ?: current.chargeSessionId
        )
        recordExternalReceipt(
            source = "CHARGER_PLUG",
            method = "EVENT",
            endpoint = "/api/watch/shift-state",
            statusCode = 200,
            isCommand = false,
            summary = "T1 ChargePoint plug-in anchored ($cleanSite)"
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

    /**
     * Logs an in-app Watch Simulator action or system watch event into the shared receipt log
     * so bench verification and real Zepp OS HTTP packets appear side-by-side on Trips.
     */
    fun recordExternalReceipt(
        source: String,
        method: String = "SIM",
        endpoint: String,
        statusCode: Int = 200,
        isCommand: Boolean = true,
        latencyMs: Long? = null,
        summary: String
    ) {
        val nowMs = System.currentTimeMillis()
        _lastWatchSyncMs.value = nowMs
        appendReceiptInternal(
            timestampMs = nowMs,
            source = source,
            method = method,
            endpoint = endpoint,
            statusCode = statusCode,
            isCommand = isCommand,
            isAuthFailure = statusCode == 401,
            latencyMs = latencyMs,
            summary = summary
        )
    }

    /**
     * Executes a real local TCP/HTTP loopback self-test against `http://127.0.0.1:<port>/api/watch/status`
     * using `X-OverBolt-Watch-Token` (never logging the token itself) to confirm that the socket
     * is bound, reachable, and returning valid JSON telemetry.
     */
    suspend fun runLoopbackSelfTest(
        portOverride: Int? = null,
        tokenOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val s = settingsProvider()
            val targetPort = (portOverride ?: activePort.takeIf { it > 0 } ?: s.watchBridgePort)
                .coerceIn(1024, 65535)
            val token = (tokenOverride ?: s.watchBridgeToken).trim()
            val startElapsed = SystemClock.elapsedRealtime()

            val conn = (URL("http://127.0.0.1:$targetPort/api/watch/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("X-OverBolt-Ping-Source", "LOOPBACK_PING")
                if (token.isNotEmpty()) {
                    setRequestProperty("X-OverBolt-Watch-Token", token)
                }
            }
            try {
                val code = conn.responseCode
                val latency = (SystemClock.elapsedRealtime() - startElapsed).coerceAtLeast(1L)
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val rawBody = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code != 200) {
                    error("HTTP $code from 127.0.0.1:$targetPort ($rawBody)")
                }
                val parsed = JSONObject(rawBody)
                val soc = parsed.optDouble("socPercent", 0.0)
                val shiftArmed = parsed.optBoolean("armShift", false)
                synchronized(receiptLock) {
                    _receiptStatus.update { cur ->
                        cur.copy(
                            isRunning = _isRunning.value,
                            port = targetPort,
                            tokenConfigured = token.isNotEmpty(),
                            lastLatencyMs = latency
                        )
                    }
                }
                val msg = "Watch Bridge OK on 127.0.0.1:$targetPort (${latency}ms • SoC ${String.format(Locale.US, "%.1f%%", soc)} • ShiftArmed=$shiftArmed)"
                OverBoltDebugLogger.log("WATCH", "SELF_TEST_OK", msg)
                msg
            } finally {
                conn.disconnect()
            }
        }
    }

    fun hasBundledWatchZpk(): Boolean {
        return runCatching {
            context.assets.list("")?.contains(WATCH_ZPK_ASSET_NAME) == true
        }.getOrDefault(false)
    }

    fun start(port: Int) {
        val safePort = port.coerceIn(1024, 65535)
        if (_isRunning.value && activePort == safePort) {
            refreshSocketStateMeta(isRunningNow = true, portNow = safePort)
            return
        }
        stop()

        acceptJob = scope.launch(Dispatchers.IO) {
            try {
                // Strictly bind to loopback 127.0.0.1 with SO_REUSEADDR so rapid Watch Bridge toggles never hit TIME_WAIT BindException
                val loopback = InetAddress.getByName("127.0.0.1")
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(loopback, safePort), 16)
                }
                serverSocket = socket
                activePort = safePort
                _isRunning.value = true
                refreshSocketStateMeta(isRunningNow = true, portNow = safePort)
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
                refreshSocketStateMeta(isRunningNow = false, portNow = safePort)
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
        val lastPort = if (activePort > 0) activePort else settingsProvider().watchBridgePort
        activePort = -1
        refreshSocketStateMeta(isRunningNow = false, portNow = lastPort)
    }

    private fun refreshSocketStateMeta(isRunningNow: Boolean, portNow: Int) {
        val hasToken = settingsProvider().watchBridgeToken.trim().isNotEmpty()
        val bundled = cachedBundledWatchInfo
        synchronized(receiptLock) {
            _receiptStatus.update { cur ->
                val watchCode = cur.connectedWatchVersionCode
                val bundledCode = bundled?.versionCode
                val updateReady = bundledCode != null && watchCode != null && bundledCode > watchCode
                cur.copy(
                    isRunning = isRunningNow,
                    port = portNow,
                    tokenConfigured = hasToken,
                    bundledWatchVersionCode = bundledCode ?: cur.bundledWatchVersionCode,
                    bundledWatchVersionName = bundled?.displayName ?: bundled?.versionName ?: cur.bundledWatchVersionName,
                    isWatchUpdateAvailable = updateReady
                )
            }
        }
    }

    private fun appendReceiptInternal(
        timestampMs: Long,
        source: String,
        method: String,
        endpoint: String,
        statusCode: Int,
        isCommand: Boolean,
        isAuthFailure: Boolean,
        latencyMs: Long? = null,
        watchVersionCode: Int? = null,
        watchVersionName: String? = null,
        summary: String
    ) {
        val s = settingsProvider()
        val bundled = cachedBundledWatchInfo
        val entry = WatchReceiptEntry(
            timestampEpochMs = timestampMs,
            source = source,
            method = method,
            endpoint = endpoint,
            statusCode = statusCode,
            summary = summary
        )
        synchronized(receiptLock) {
            _receiptStatus.update { cur ->
                val nextWatchCode = watchVersionCode ?: cur.connectedWatchVersionCode
                val nextWatchName = watchVersionName ?: cur.connectedWatchVersionName
                val bundledCode = bundled?.versionCode ?: cur.bundledWatchVersionCode
                val updateReady = bundledCode != null && nextWatchCode != null && bundledCode > nextWatchCode
                cur.copy(
                    isRunning = _isRunning.value,
                    port = if (activePort > 0) activePort else s.watchBridgePort,
                    tokenConfigured = s.watchBridgeToken.trim().isNotEmpty(),
                    totalPacketsReceived = cur.totalPacketsReceived + 1,
                    totalCommandsReceived = cur.totalCommandsReceived + if (isCommand) 1 else 0,
                    authFailuresCount = cur.authFailuresCount + if (isAuthFailure) 1 else 0,
                    lastPacketEpochMs = timestampMs,
                    lastLatencyMs = latencyMs ?: cur.lastLatencyMs,
                    lastSource = source,
                    lastEndpoint = "$method $endpoint",
                    lastPayloadSummary = summary,
                    connectedWatchVersionCode = nextWatchCode,
                    connectedWatchVersionName = nextWatchName,
                    bundledWatchVersionCode = bundledCode,
                    bundledWatchVersionName = bundled?.displayName ?: bundled?.versionName ?: cur.bundledWatchVersionName,
                    isWatchUpdateAvailable = updateReady,
                    recentReceipts = (listOf(entry) + cur.recentReceipts).take(12)
                )
            }
        }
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

            // Support local browser emulator CORS preflight requests on 127.0.0.1
            if (method == "OPTIONS") {
                sendCorsOptionsOk(sock)
                return
            }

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

            val reqSource = if (headers["x-overbolt-ping-source"].equals("LOOPBACK_PING", ignoreCase = true)) {
                "LOOPBACK_PING"
            } else {
                "ZEPP_HTTP"
            }
            val headerWatchCode = headers["x-overbolt-watch-version-code"]?.toIntOrNull()?.takeIf { it > 0 }
            val headerWatchName = headers["x-overbolt-watch-version-name"]?.takeIf { it.isNotBlank() }

            // Optional local shared-secret verification using constant-time digest equality
            val expectedToken = settingsProvider().watchBridgeToken.trim()
            if (expectedToken.isNotEmpty()) {
                val provided = headers["x-overbolt-watch-token"].orEmpty()
                if (!constantTimeEquals(expectedToken, provided)) {
                    appendReceiptInternal(
                        timestampMs = System.currentTimeMillis(),
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 401,
                        isCommand = false,
                        isAuthFailure = true,
                        summary = "Rejected: X-OverBolt-Watch-Token mismatch (HTTP 401)"
                    )
                    sendJson(
                        sock,
                        401,
                        "Unauthorized",
                        JSONObject().put("ok", false).put("error", "Invalid X-OverBolt-Watch-Token")
                    )
                    return
                }
            }

            val nowMs = System.currentTimeMillis()
            _lastWatchSyncMs.value = nowMs

            // Support `/api/watch/trip/{business|personal|commute|medical|charity}` path aliases used by HTML emulator
            val tripSuffixMatch = Regex("^/(?:api/)?watch/trip/([A-Za-z_]+)$").find(path)

            when {
                method == "GET" && (path == "/api/watch/status" || path == "/watch/status" || path == "/status") -> {
                    val statusPayload = buildStatusJson(incomingWatchCode = headerWatchCode)
                    val socVal = statusPayload.optDouble("socPercent", 0.0)
                    val versionTag = headerWatchName?.let { " • Watch v$it" }.orEmpty()
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 200,
                        isCommand = false,
                        isAuthFailure = false,
                        watchVersionCode = headerWatchCode,
                        watchVersionName = headerWatchName,
                        summary = "Telemetry sync OK (SoC ${String.format(Locale.US, "%.1f%%", socVal)}$versionTag)"
                    )
                    sendJson(sock, 200, "OK", statusPayload)
                }

                method == "POST" && (
                    path == "/api/watch/classify" ||
                        path == "/watch/classify" ||
                        path == "/watch/trip-tag" ||
                        path == "/api/watch/trip-tag" ||
                        tripSuffixMatch != null
                    ) -> {
                    val pathTag = tripSuffixMatch?.groupValues?.getOrNull(1)
                    val queryTag = Regex("(?:^|&)(?:type|tag|classification)=([A-Za-z_]+)")
                        .find(queryString)?.groupValues?.get(1)
                    val requestedTag = runCatching {
                        val obj = JSONObject(bodyPart.ifBlank { "{}" })
                        obj.optString("classification")
                            .ifBlank { obj.optString("tag") }
                            .ifBlank { pathTag ?: queryTag ?: "BUSINESS" }
                    }.getOrDefault(pathTag ?: queryTag ?: "BUSINESS").uppercase(Locale.US)

                    val classification = when (requestedTag) {
                        "BUSINESS" -> TripClassification.BUSINESS
                        "COMMUTE" -> TripClassification.COMMUTE
                        "MEDICAL" -> TripClassification.MEDICAL
                        "CHARITY" -> TripClassification.CHARITY
                        else -> TripClassification.PERSONAL
                    }
                    val latest = latestTripProvider()
                    if (latest == null) {
                        appendReceiptInternal(
                            timestampMs = nowMs,
                            source = reqSource,
                            method = method,
                            endpoint = path,
                            statusCode = 404,
                            isCommand = true,
                            isAuthFailure = false,
                            summary = "Trip tag ${classification.name} received (no saved trip yet)"
                        )
                        sendJson(
                            sock,
                            404,
                            "Not Found",
                            JSONObject().put("ok", false).put("message", "No logged trip yet to classify")
                        )
                    } else {
                        onClassifyLatestTrip(classification)
                        appendReceiptInternal(
                            timestampMs = nowMs,
                            source = reqSource,
                            method = method,
                            endpoint = path,
                            statusCode = 200,
                            isCommand = true,
                            isAuthFailure = false,
                            summary = "Tagged Trip #${latest.id} as ${classification.name}"
                        )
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

                method == "POST" && (
                    path == "/api/watch/remote-climate" ||
                        path == "/watch/remote-climate" ||
                        path == "/api/watch/climate" ||
                        path == "/watch/climate"
                    ) -> {
                    onTriggerRemoteClimate()
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 200,
                        isCommand = true,
                        isAuthFailure = false,
                        summary = "Remote Climate Start command received from watch"
                    )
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
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 200,
                        isCommand = true,
                        isAuthFailure = false,
                        summary = "Sentry Family Pass (${mins}m) granted from watch"
                    )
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
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 200,
                        isCommand = true,
                        isAuthFailure = false,
                        summary = "Traffic Stop Shield ARMED from wrist"
                    )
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
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 200,
                        isCommand = false,
                        isAuthFailure = false,
                        summary = "Shift state polled (armed=${armed.armed}, site=${armed.site})"
                    )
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
                        appendReceiptInternal(
                            timestampMs = nowMs,
                            source = reqSource,
                            method = method,
                            endpoint = path,
                            statusCode = 400,
                            isCommand = true,
                            isAuthFailure = false,
                            summary = "Malformed shift-audit JSON payload (HTTP 400)"
                        )
                        sendJson(sock, 400, "Bad Request", JSONObject().put("ok", false).put("error", "Invalid JSON body"))
                    } else {
                        val s = settingsProvider()
                        val armed = _armedShiftState.value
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

                        appendReceiptInternal(
                            timestampMs = nowMs,
                            source = reqSource,
                            method = method,
                            endpoint = path,
                            statusCode = 200,
                            isCommand = true,
                            isAuthFailure = false,
                            summary = "FLSA Shift Audit saved (${enriched.totalUnpaidSeconds}s • $profileType • 2x $${String.format(Locale.US, "%.2f", enriched.flsaLiquidated2xOwedUsd)})"
                        )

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
                    appendReceiptInternal(
                        timestampMs = nowMs,
                        source = reqSource,
                        method = method,
                        endpoint = path,
                        statusCode = 404,
                        isCommand = false,
                        isAuthFailure = false,
                        summary = "Unknown endpoint: $path (HTTP 404)"
                    )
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

    private fun buildStatusJson(incomingWatchCode: Int? = null): JSONObject {
        val t = telemetryProvider()
        val s = settingsProvider()
        val trip = latestTripProvider()
        val bundled = cachedBundledWatchInfo
        val effectiveWatchCode = incomingWatchCode ?: _receiptStatus.value.connectedWatchVersionCode
        val watchUpdateAvailable = bundled != null && effectiveWatchCode != null && bundled.versionCode > effectiveWatchCode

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
            put("androidVersionCode", com.example.BuildConfig.VERSION_CODE)
            put("androidVersionName", com.example.BuildConfig.VERSION_NAME)
            if (bundled != null) {
                put("bundledWatchVersionCode", bundled.versionCode)
                put("bundledWatchVersionName", bundled.versionName)
            }
            put("watchUpdateAvailable", watchUpdateAvailable)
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
        writer.write("Access-Control-Allow-Origin: *\r\n")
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

    private fun sendCorsOptionsOk(socket: Socket) {
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        writer.write("HTTP/1.1 204 No Content\r\n")
        writer.write("Access-Control-Allow-Origin: *\r\n")
        writer.write("Access-Control-Allow-Methods: GET, POST, OPTIONS\r\n")
        writer.write("Access-Control-Allow-Headers: Content-Type, X-OverBolt-Watch-Token, X-OverBolt-Ping-Source, X-OverBolt-Watch-Version-Code, X-OverBolt-Watch-Version-Name\r\n")
        writer.write("Content-Length: 0\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.flush()
    }

    private fun sendJson(socket: Socket, statusCode: Int, statusText: String, payload: JSONObject) {
        val bodyBytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))
        writer.write("HTTP/1.1 $statusCode $statusText\r\n")
        writer.write("Content-Type: application/json; charset=utf-8\r\n")
        writer.write("Access-Control-Allow-Origin: *\r\n")
        writer.write("Access-Control-Allow-Headers: Content-Type, X-OverBolt-Watch-Token, X-OverBolt-Ping-Source, X-OverBolt-Watch-Version-Code, X-OverBolt-Watch-Version-Name\r\n")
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
        const val WATCH_BUILD_INFO_ASSET_NAME = "watch_build_info.json"
    }
}
