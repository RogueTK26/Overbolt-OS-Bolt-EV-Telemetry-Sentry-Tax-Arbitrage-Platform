package com.example.overbolt.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * =========================================================================================
 * OVERBOLT OS — OPEN-METEO FROST CURVE, ABRP TELEMETRY WEBHOOK & ESP32-S3 BRIDGE CLIENT
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Uses OkHttp (industry-standard Android HTTP library) to talk to 3 real external endpoints:
 *   1. Open-Meteo Free Weather API -> Pulls real ambient temp, dew point, humidity, cloud cover,
 *      and wind speed for your parked GPS coordinate to compute Feature #19's Windshield Frost
 *      Threat & 7.5 kW Bolt Heater Thaw Curve (telling you exact minute to Remote Start!).
 *   2. ABRP Premium Telemetry Webhook -> Pushes live Bolt SoC, kW, temp, and GPS every few
 *      seconds so ABRP updates arrival % while OverBolt OS holds the single Vgate BLE link!
 *   3. Your LILYGO T-SIM7080G ESP32-S3 In-Car Bridge -> Sends Remote Climate Start, Live
 *      Sentry Snapshot requests, and IIWEY N5 Wi-Fi wake triggers over Home/Work Wi-Fi or 1NCE!
 */
class WeatherFrostAndExternalApisClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    data class FrostThawForecast(
        val ambientTempF: Double,
        val dewPointF: Double,
        val relativeHumidityPct: Int,
        val windSpeedMph: Double,
        val cloudCoverPct: Int,
        val frostThreatLevel: String,          // NONE, LIGHT_DEW, RADIATIVE_FROST, HEAVY_ICE_GLAZE
        val estimatedDefrostMinutes: Int,      // Based on 2021 Bolt 7.5 kW resistance heater curve
        val recommendedRemoteStartTime: String,// e.g., "7:16 AM (14 min before 7:30 AM departure)"
        val plugInColdWeatherAdvice: String,
        val fetchedAtSummary: String
    )

    data class RouteDistanceVerification(
        val verifiedMiles: Double,
        val providerUsed: String // "GOOGLE_ROADS_API" | "OSRM" | "GPS_HAVERSINE"
    )

    data class Esp32ActionResult(
        val success: Boolean,
        val message: String
    )

    data class DownloadedIrsTaxRule(
        val taxYear: Int,
        val effectiveStartDate: String,
        val effectiveEndDate: String,
        val businessRatePerMile: Double,
        val medicalMovingRatePerMile: Double,
        val charityRatePerMile: Double
    )

    data class IrsRatesSyncResult(
        val sourceLabel: String,
        val rules: List<DownloadedIrsTaxRule>
    )

    /**
     * Feature #19: Fetches real weather from Open-Meteo and models radiative windshield frost
     * formation (glass can frost even at 36°F air temp on clear, low-wind nights when dew point
     * is near freezing) + calculates the 2021 Bolt 7.5 kW heater defrost curve!
     */
    suspend fun fetchFrostAndThawForecast(
        latitude: Double,
        longitude: Double,
        plannedDepartureHour: Int,
        plannedDepartureMinute: Int,
        currentSocPercent: Double,
        isPluggedIn: Boolean
    ): Result<FrostThawForecast> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,relative_humidity_2m,dew_point_2m,cloud_cover,wind_speed_10m" +
                "&temperature_unit=fahrenheit&wind_speed_unit=mph"

            val request = Request.Builder().url(url).get().build()
            val body = httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) error("Open-Meteo HTTP ${resp.code}")
                resp.body?.string() ?: error("Empty Open-Meteo response")
            }

            val current = JSONObject(body).getJSONObject("current")
            val tempF = current.optDouble("temperature_2m", 45.0)
            val humidity = current.optInt("relative_humidity_2m", 60)
            val dewPointF = current.optDouble("dew_point_2m", 35.0)
            val cloudCover = current.optInt("cloud_cover", 40)
            val windMph = current.optDouble("wind_speed_10m", 5.0)

            // Clear skies (<30% clouds) allow radiative glass cooling ~4-6°F below ambient air temp
            val radiativeCoolingDropF = if (cloudCover < 30 && windMph < 8.0) 5.0 else 1.5
            val estimatedGlassTempF = tempF - radiativeCoolingDropF
            val dewSpreadF = estimatedGlassTempF - dewPointF

            val threatLevel = when {
                estimatedGlassTempF <= 24.0 && humidity >= 75 -> "HEAVY_ICE_GLAZE"
                estimatedGlassTempF <= 32.0 && dewSpreadF <= 4.0 -> "RADIATIVE_FROST"
                estimatedGlassTempF <= 37.0 && (humidity >= 65 || cloudCover < 35) -> "LIGHT_DEW"
                else -> "NONE"
            }

            // Bolt 7.5 kW cabin heater curve: ~0.38 min per °F below 45°F glass target + frost latent heat
            val baseWarmupMins = max(0.0, (45.0 - estimatedGlassTempF) * 0.38)
            val frostLatentPenalty = when (threatLevel) {
                "HEAVY_ICE_GLAZE" -> 8.0
                "RADIATIVE_FROST" -> 5.0
                "LIGHT_DEW" -> 2.0
                else -> 0.0
            }
            val defrostMins = if (threatLevel == "NONE" && tempF >= 50.0) 0 else (baseWarmupMins + frostLatentPenalty).roundToInt().coerceIn(5, 20)

            // Calculate exact clock time to fire Remote Start before planned departure
            val totalDepartureMins = plannedDepartureHour * 60 + plannedDepartureMinute
            val startMins = ((totalDepartureMins - defrostMins - 2) + 1440) % 1440
            val recH24 = startMins / 60
            val recM = startMins % 60
            val amPm = if (recH24 >= 12) "PM" else "AM"
            val recH12 = when {
                recH24 == 0 -> 12
                recH24 > 12 -> recH24 - 12
                else -> recH24
            }
            val remoteStartFormatted = if (defrostMins == 0) {
                "No defrost pre-heat required"
            } else {
                String.format(Locale.US, "%d:%02d %s (%d min thaw curve)", recH12, recM, amPm, defrostMins)
            }

            val plugAdvice = when {
                tempF <= 32.0 && !isPluggedIn && currentSocPercent < 50.0 ->
                    "PLUG IN TONIGHT: Below 32°F & under 50% SoC — plug into NeoCharge so the 7.5 kW morning pre-heat draws house power instead of HV battery!"
                tempF <= 32.0 && !isPluggedIn ->
                    "COLD SOAK WARNING: Plug in if possible so the 2.2 kW battery heater protects your cells overnight."
                else ->
                    "Thermal conditions safe. Pre-condition from wall power whenever plugged in."
            }

            val stamp = SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date())
            FrostThawForecast(
                ambientTempF = tempF,
                dewPointF = dewPointF,
                relativeHumidityPct = humidity,
                windSpeedMph = windMph,
                cloudCoverPct = cloudCover,
                frostThreatLevel = threatLevel,
                estimatedDefrostMinutes = defrostMins,
                recommendedRemoteStartTime = remoteStartFormatted,
                plugInColdWeatherAdvice = plugAdvice,
                fetchedAtSummary = "Open-Meteo Live ($stamp)"
            )
        }
    }

    /**
     * Feature #7: Pushes live 2021 Bolt EV OBD2 telemetry directly into your ABRP Premium cloud
     * account so ABRP tracks live SoC while OverBolt OS retains the single Vgate BLE connection!
     */
    suspend fun pushTelemetryToAbrp(
        abrpUserToken: String,
        socPercent: Double,
        powerKw: Double,
        speedMph: Double,
        lat: Double,
        lon: Double,
        packTempF: Double,
        isCharging: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(abrpUserToken.isNotBlank()) { "Enter your ABRP Generic OBD Token in Vault settings first." }
            val tempC = (packTempF - 32.0) * 5.0 / 9.0
            val speedKph = speedMph * 1.60934
            val tlmJson = JSONObject().apply {
                put("utc", System.currentTimeMillis() / 1000L)
                put("soc", socPercent)
                put("power", powerKw)
                put("speed", speedKph)
                put("lat", lat)
                put("lon", lon)
                put("is_charging", if (isCharging) 1 else 0)
                put("batt_temp", tempC)
                put("car_model", "chevy:bolt:21:66:other")
            }
            val encodedTlm = URLEncoder.encode(tlmJson.toString(), "UTF-8")
            val url = "https://api.iternio.com/1/tlm/send?token=${URLEncoder.encode(abrpUserToken, "UTF-8")}&tlm=$encodedTlm"
            val req = Request.Builder()
                .url(url)
                .post("".toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("ABRP HTTP ${resp.code}")
                "Pushed live Bolt SoC (${String.format(Locale.US, "%.1f", socPercent)}%) to ABRP Premium"
            }
        }
    }

    /**
     * Talks to your in-car LILYGO T-SIM7080G ESP32-S3 bridge over Wi-Fi / LAN / 1NCE tunnel
     * to trigger Remote Climate Start, fetch Sentry Mode status, or pulse the IIWEY N5 Wi-Fi button.
     */
    suspend fun sendEsp32BridgeCommand(
        esp32BaseUrl: String,
        endpointPath: String,
        esp32AuthToken: String = ""
    ): Esp32ActionResult = withContext(Dispatchers.IO) {
        val cleanBase = esp32BaseUrl.trimEnd('/')
        val fullUrl = "$cleanBase$endpointPath"
        runCatching {
            val builder = Request.Builder()
                .url(fullUrl)
                .post("{}".toRequestBody("application/json".toMediaType()))
            if (esp32AuthToken.isNotBlank()) {
                builder.header("X-OverBolt-Token", esp32AuthToken.trim())
            }
            val req = builder.build()
            httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty().take(120)
                if (resp.isSuccessful) {
                    Esp32ActionResult(true, "ESP32-S3 OK ($endpointPath): $text")
                } else {
                    Esp32ActionResult(false, "ESP32-S3 HTTP ${resp.code} on $endpointPath")
                }
            }
        }.getOrElse { err ->
            Esp32ActionResult(
                false,
                "ESP32-S3 unreachable at $fullUrl (${err.localizedMessage ?: "offline"}). Verify Home/Work Wi-Fi or 1NCE endpoint."
            )
        }
    }

    /**
     * Downloads the latest annual IRS Standard Mileage Rates either from an optional user-configured
     * JSON feed (such as `docs/irs_mileage_rates.json` hosted in your GitHub repo) OR directly by
     * parsing the official IRS Standard Mileage Rates page at `irs.gov`.
     */
    suspend fun fetchLatestIrsMileageRates(
        customJsonFeedUrl: String = ""
    ): Result<IrsRatesSyncResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanCustomUrl = customJsonFeedUrl.trim()
            if (cleanCustomUrl.isNotBlank()) {
                require(cleanCustomUrl.startsWith("https://") || cleanCustomUrl.startsWith("http://")) {
                    "IRS feed URL must start with https:// or http://"
                }
                val req = Request.Builder().url(cleanCustomUrl).get().build()
                val body = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Feed HTTP ${resp.code}")
                    resp.body?.string() ?: error("Empty IRS JSON feed response")
                }
                val parsed = parseIrsRatesJsonFeed(body)
                require(parsed.isNotEmpty()) { "No valid IRS mileage rules found in JSON feed." }
                IrsRatesSyncResult(sourceLabel = "Custom JSON Feed", rules = parsed)
            } else {
                val irsUrl = "https://www.irs.gov/tax-professionals/standard-mileage-rates"
                val req = Request.Builder()
                    .url(irsUrl)
                    .header("User-Agent", "OverBolt-OS-Android/1.0 (OpenSource)")
                    .get()
                    .build()
                val html = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("IRS.gov HTTP ${resp.code}")
                    resp.body?.string() ?: error("Empty IRS.gov response")
                }
                val parsed = parseIrsGovStandardMileageHtml(html)
                require(parsed.isNotEmpty()) {
                    "Could not parse mileage table from IRS.gov (layout may have changed). Use a custom JSON feed or enter the rate manually below."
                }
                IrsRatesSyncResult(sourceLabel = "Official IRS.gov", rules = parsed)
            }
        }
    }

    private fun parseIrsRatesJsonFeed(rawJson: String): List<DownloadedIrsTaxRule> {
        val trimmed = rawJson.trim()
        val arr = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).optJSONArray("rates") ?: JSONArray()
        }
        val out = mutableListOf<DownloadedIrsTaxRule>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val year = obj.optInt("taxYear", -1)
            val biz = obj.optDouble("businessRatePerMile", -1.0)
            if (year !in 2015..2045 || biz !in 0.10..5.00) continue
            val med = obj.optDouble("medicalMovingRatePerMile", if (year >= 2026) 0.205 else 0.21).coerceIn(0.05, 5.00)
            val char = obj.optDouble("charityRatePerMile", 0.14).coerceIn(0.05, 5.00)
            val start = obj.optString("effectiveStartDate", "$year-01-01").ifBlank { "$year-01-01" }
            val end = obj.optString("effectiveEndDate", "$year-12-31").ifBlank { "$year-12-31" }
            out.add(
                DownloadedIrsTaxRule(
                    taxYear = year,
                    effectiveStartDate = start,
                    effectiveEndDate = end,
                    businessRatePerMile = biz,
                    medicalMovingRatePerMile = med,
                    charityRatePerMile = char
                )
            )
        }
        return out.sortedWith(compareByDescending<DownloadedIrsTaxRule> { it.taxYear }.thenByDescending { it.effectiveStartDate })
    }

    private fun parseIrsGovStandardMileageHtml(html: String): List<DownloadedIrsTaxRule> {
        val rowRegex = Regex("<tr[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val cellRegex = Regex("<t[dh][^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val tagStrip = Regex("<[^>]+>")
        val yearRegex = Regex("\\b(20[2-3][0-9])\\b")
        val centsRegex = Regex("(\\d{1,3}(?:\\.\\d{1,2})?)\\s*(?:cents|¢)", RegexOption.IGNORE_CASE)
        val dollarRegex = Regex("\\$\\s*(0\\.\\d{2,3}|1\\.\\d{2,3})")

        val byWindow = linkedMapOf<String, DownloadedIrsTaxRule>()
        for (rowMatch in rowRegex.findAll(html)) {
            val cells = cellRegex.findAll(rowMatch.groupValues[1]).map { m ->
                tagStrip.replace(m.groupValues[1], " ")
                    .replace("&nbsp;", " ")
                    .replace("&#160;", " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }.toList()
            if (cells.size < 2) continue

            val year = yearRegex.find(cells[0])?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (year !in 2020..2035) continue

            fun parseRate(cellText: String): Double? {
                centsRegex.find(cellText)?.groupValues?.get(1)?.toDoubleOrNull()?.let { c ->
                    val d = c / 100.0
                    if (d in 0.10..5.00) return d
                }
                dollarRegex.find(cellText)?.groupValues?.get(1)?.toDoubleOrNull()?.let { d ->
                    if (d in 0.10..5.00) return d
                }
                return null
            }

            val labelLower = cells[0].lowercase(Locale.US)
            val (startDate, endDate) = when {
                labelLower.contains("jul") && (labelLower.contains("dec") || labelLower.contains("7/1")) ->
                    "$year-07-01" to "$year-12-31"
                labelLower.contains("jan") && (labelLower.contains("jun") || labelLower.contains("6/30")) ->
                    "$year-01-01" to "$year-06-30"
                else -> "$year-01-01" to "$year-12-31"
            }

            val biz = parseRate(cells[1]) ?: continue
            val charRate = cells.getOrNull(2)?.let { parseRate(it) } ?: 0.14
            val medRate = cells.getOrNull(3)?.let { parseRate(it) } ?: if (year >= 2026) 0.205 else 0.21
            val key = "$year|$startDate"
            if (!byWindow.containsKey(key)) {
                byWindow[key] = DownloadedIrsTaxRule(
                    taxYear = year,
                    effectiveStartDate = startDate,
                    effectiveEndDate = endDate,
                    businessRatePerMile = biz,
                    medicalMovingRatePerMile = medRate,
                    charityRatePerMile = charRate
                )
            }
        }
        return byWindow.values.sortedWith(
            compareByDescending<DownloadedIrsTaxRule> { it.taxYear }.thenByDescending { it.effectiveStartDate }
        )
    }

    /**
     * Section 3.1 Absorbed MileTrack Offline / MileAudit Pro:
     * Opt-in tiered trip distance verification pipeline:
     *  1. Optional user-entered Google Maps Roads API key (never hardcoded; geometry immediately discarded)
     *  2. Free OSRM route distance fallback (`overview=false`, zero geometry stored)
     *  3. Raw offline GPS Haversine fallback
     */
    suspend fun verifyTripRouteDistanceMiles(
        points: List<Pair<Double, Double>>,
        googleRoadsApiKey: String
    ): Result<RouteDistanceVerification> = withContext(Dispatchers.IO) {
        runCatching {
            val validPts = points.filter { (lat, lon) ->
                lat in -90.0..90.0 && lon in -180.0..180.0 && (lat != 0.0 || lon != 0.0)
            }
            require(validPts.size >= 2) { "Trip needs at least 2 valid GPS coordinates to verify route distance." }

            val cleanKey = googleRoadsApiKey.trim()
            if (cleanKey.isNotBlank()) {
                val roadsMiles = runCatching {
                    val sample = validPts.take(100)
                    val pathParam = sample.joinToString("|") { (lat, lon) -> "$lat,$lon" }
                    val url = "https://roads.googleapis.com/v1/snapToRoads" +
                        "?path=${URLEncoder.encode(pathParam, "UTF-8")}" +
                        "&interpolate=true&key=${URLEncoder.encode(cleanKey, "UTF-8")}"
                    val req = Request.Builder().url(url).get().build()
                    val body = httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) error("Google Roads HTTP ${resp.code}")
                        resp.body?.string() ?: error("Empty Roads API response")
                    }
                    val snappedArr = JSONObject(body).optJSONArray("snappedPoints") ?: JSONArray()
                    val ephemeralPts = mutableListOf<Pair<Double, Double>>()
                    for (i in 0 until snappedArr.length()) {
                        val loc = snappedArr.optJSONObject(i)?.optJSONObject("location") ?: continue
                        ephemeralPts.add(loc.optDouble("latitude") to loc.optDouble("longitude"))
                    }
                    val d = calculateHaversineMiles(ephemeralPts)
                    ephemeralPts.clear() // Discard Google road geometry immediately in memory per ToS
                    require(d > 0.01) { "Roads API returned zero distance" }
                    d
                }.getOrNull()
                if (roadsMiles != null) {
                    return@runCatching RouteDistanceVerification(
                        verifiedMiles = roadsMiles,
                        providerUsed = "GOOGLE_ROADS_API"
                    )
                }
            }

            val osrmMiles = runCatching {
                val start = validPts.first()
                val end = validPts.last()
                val url = "https://router.project-osrm.org/route/v1/driving/" +
                    "${start.second},${start.first};${end.second},${end.first}?overview=false"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "OverBolt-OS-Android/2.1 (OpenSource)")
                    .get()
                    .build()
                val body = httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("OSRM HTTP ${resp.code}")
                    resp.body?.string() ?: error("Empty OSRM response")
                }
                val routes = JSONObject(body).optJSONArray("routes") ?: JSONArray()
                val meters = routes.optJSONObject(0)?.optDouble("distance", 0.0) ?: 0.0
                val mi = meters * 0.000621371
                require(mi > 0.01) { "OSRM returned zero distance" }
                mi
            }.getOrNull()
            if (osrmMiles != null) {
                return@runCatching RouteDistanceVerification(
                    verifiedMiles = osrmMiles,
                    providerUsed = "OSRM"
                )
            }

            RouteDistanceVerification(
                verifiedMiles = calculateHaversineMiles(validPts),
                providerUsed = "GPS_HAVERSINE"
            )
        }
    }

    fun calculateHaversineMiles(points: List<Pair<Double, Double>>): Double {
        if (points.size < 2) return 0.0
        var totalMiles = 0.0
        val earthRadiusMiles = 3958.7613
        for (i in 0 until points.size - 1) {
            val (lat1, lon1) = points[i]
            val (lat2, lon2) = points[i + 1]
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2.0).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2.0).pow(2.0)
            val c = 2.0 * asin(sqrt(a.coerceIn(0.0, 1.0)))
            totalMiles += earthRadiusMiles * c
        }
        return (totalMiles * 100.0).roundToInt() / 100.0
    }
}
