package com.example.overbolt.auto

import android.app.Presentation
import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.example.overbolt.data.local.ChargeSessionEntity
import com.example.overbolt.data.local.ChargerStationEntity
import com.example.overbolt.data.local.OverBoltDatabase
import com.example.overbolt.data.local.TripClassification
import com.example.overbolt.data.local.TripEntity
import com.example.overbolt.data.local.UtilityTouRateEntity
import com.example.overbolt.data.prefs.OverBoltPreferences
import com.example.overbolt.data.prefs.OverBoltSettings
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.network.WeatherFrostAndExternalApisClient
import com.example.overbolt.obd.BoltLiveTelemetry
import com.example.overbolt.obd.ObdConnectionState
import com.example.overbolt.theater.CarTheaterWebViewConfigurator
import com.example.overbolt.theater.OverBoltDashVideoBus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — ANDROID AUTO 10.2" BOLT EV DASHBOARD SCREENS (CAR API LEVEL 1+)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Android Auto strictly enforces distraction-optimized templates so drivers can glance at
 * critical telemetry and tap large targets safely while driving. Every screen below uses
 * Car API Level 1 `ListTemplate` + `SectionedItemList` so it runs cleanly on EVERY version
 * of Android Auto and AAWireless TWO+ without crashing on host version mismatches!
 */

/**
 * Screen 1 (Home): Live 2021 Bolt EV Telemetry, TOU Guard, IRS Deduction Summary & Sub-Menus.
 */
class OverBoltAutoCockpitScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val database = OverBoltDatabase.getInstance(carContext)
    private val preferences = OverBoltPreferences(carContext)

    private var telemetry: BoltLiveTelemetry = OverBoltCarSharedBus.latestTelemetry.value
    private var settings: OverBoltSettings = OverBoltSettings()
    private var trips: List<TripEntity> = emptyList()
    private var touRates: List<UtilityTouRateEntity> = emptyList()
    private var lastInvalidateMs = 0L
    private var collectorJob: Job? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        refreshFromRoom()
        collectorJob?.cancel()
        collectorJob = lifecycleScope.launch {
            OverBoltCarSharedBus.latestTelemetry.collect { live ->
                telemetry = live
                val now = System.currentTimeMillis()
                // Throttle dash refreshes to at most once every 1.5s to stay well within Android Auto limits
                if (now - lastInvalidateMs >= 1500L) {
                    lastInvalidateMs = now
                    invalidate()
                }
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        collectorJob?.cancel()
        collectorJob = null
    }

    private fun refreshFromRoom() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                settings = preferences.settingsFlow.first()
                trips = database.dao().getAllTripsOnce()
                touRates = database.dao().getAllTouRatesOnce()
            }
            lastInvalidateMs = System.currentTimeMillis()
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val t = telemetry
        val isLive = t.connectionState == ObdConnectionState.CONNECTED_LIVE_CAN
        val socText = if (t.displayedSocPercent > 0.1) {
            String.format(Locale.US, "%.1f%% (%.1f kWh)", t.displayedSocPercent, t.remainingKwh)
        } else {
            "Waiting for Vgate OBD2"
        }
        val powerText = if (isLive) {
            String.format(Locale.US, "%+.1f kW • Pack %.0f°F • 12V %.2fV", t.instantPowerKw, t.packTempFahrenheit, t.aux12vVolts)
        } else {
            String.format(Locale.US, "12V %.2fV • Open phone app to connect Vgate 2S", t.aux12vVolts)
        }

        val touGuard = OverBoltDriverSafetyAndCareEngine.evaluateTouPeakChargingGuard(
            touRates = touRates,
            isCurrentlyCharging = t.isChargerPluggedIn
        )
        val ytdIrs = trips.sumOf { it.irsDeductionValueUsd }
        val ytdArb = trips.sumOf { it.netEvTaxArbitrageProfitUsd }

        val telemetryList = ItemList.Builder()
            .addItem(
                Row.Builder()
                    .setTitle("2021 Bolt EV • $socText")
                    .addText(powerText)
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle(
                        if (isLive) String.format(Locale.US, "%.0f mph • Odo %.0f mi", t.speedMph, t.odometerMiles)
                        else String.format(Locale.US, "FIFO Pool: $%.3f/kWh (%.0f%% Free)", settings.poolPaidDollars / settings.poolCurrentKwh.coerceAtLeast(1.0), settings.poolFreePercent)
                    )
                    .addText(touGuard.activeWindowLabel)
                    .build()
            )
            .build()

        val mirrorArmed = OverBoltDashVideoBus.isPhoneMirrorArmed.value
        val toolsList = ItemList.Builder()
            .addItem(
                Row.Builder()
                    .setTitle(if (mirrorArmed) "Dash Video Theater (MIRROR ARMED)" else "Dash Video Theater (Parked)")
                    .addText(
                        if (mirrorArmed) "Tap to show your phone's signed-in YouTube right on this 10.2\" screen"
                        else "Play YouTube on this 10.2\" Bolt dash (or arm phone mirror in Media tab)"
                    )
                    .setBrowsable(true)
                    .setOnClickListener {
                        OverBoltDebugLogger.logUiPress("AA_OPEN_DASH_THEATER", "mirrorArmed=$mirrorArmed")
                        screenManager.push(OverBoltAutoVideoScreen(carContext))
                    }
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("Recent Trips & IRS Ledger (${trips.size})")
                    .addText(String.format(Locale.US, "YTD IRS: $%.2f • Net EV Arbitrage: $%.2f", ytdIrs, ytdArb))
                    .setBrowsable(true)
                    .setOnClickListener { screenManager.push(OverBoltAutoTripsScreen(carContext)) }
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("EV Chargers & TOU Peak Guard")
                    .addText(touGuard.recommendation.take(64))
                    .setBrowsable(true)
                    .setOnClickListener { screenManager.push(OverBoltAutoChargersScreen(carContext)) }
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("ESP32-S3 Remote Fob & Blizzard")
                    .addText("Remote Climate • 2-Cycle Blizzard • Loaner Unlock")
                    .setBrowsable(true)
                    .setOnClickListener { screenManager.push(OverBoltAutoEsp32Screen(carContext)) }
                    .build()
            )
            .build()

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Refresh")
                    .setOnClickListener {
                        refreshFromRoom()
                        CarToast.makeText(carContext, "Refreshed Bolt EV data", CarToast.LENGTH_SHORT).show()
                    }
                    .build()
            )
            .build()

        return ListTemplate.Builder()
            .setTitle("OverBolt OS • 2021 Bolt EV")
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actionStrip)
            .addSectionedList(SectionedItemList.create(telemetryList, "Live Bolt Telemetry"))
            .addSectionedList(SectionedItemList.create(toolsList, "Dash Controls & Ledgers"))
            .build()
    }
}

/**
 * Screen 2: Recent IRS Schedule C Trips + One-Tap Reclassify (Business <-> Personal) on the dash.
 */
class OverBoltAutoTripsScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val database = OverBoltDatabase.getInstance(carContext)
    private var trips: List<TripEntity> = emptyList()
    private var isLoading = true

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        loadTrips()
    }

    private fun loadTrips() {
        lifecycleScope.launch {
            trips = withContext(Dispatchers.IO) { database.dao().getAllTripsOnce() }
            isLoading = false
            invalidate()
        }
    }

    private fun toggleTripClassification(trip: TripEntity) {
        val nextClass = if (trip.classification == TripClassification.BUSINESS) {
            TripClassification.PERSONAL
        } else {
            TripClassification.BUSINESS
        }
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                val miles = trip.verifiedDistanceMiles ?: trip.rawDistanceMiles
                val isoDate = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(trip.startTimeEpochMs))
                val rule = database.dao().getTaxRuleForDate(isoDate) ?: database.dao().getTaxRuleForYear(trip.taxYear)
                val rate = rule?.businessRatePerMile ?: 0.725
                val newIrs = if (nextClass == TripClassification.BUSINESS) miles * rate else 0.0
                val newArb = newIrs - trip.paidElectricityCostUsd
                database.dao().updateTrip(
                    trip.copy(
                        classification = nextClass,
                        irsDeductionValueUsd = newIrs,
                        netEvTaxArbitrageProfitUsd = newArb
                    )
                )
            }
            CarToast.makeText(carContext, "Trip marked ${nextClass.name}", CarToast.LENGTH_SHORT).show()
            loadTrips()
        }
    }

    override fun onGetTemplate(): Template {
        if (isLoading) {
            return ListTemplate.Builder()
                .setTitle("IRS Trips Ledger")
                .setHeaderAction(Action.BACK)
                .setLoading(true)
                .build()
        }

        val listBuilder = ItemList.Builder()
            .setNoItemsMessage("No trips logged yet. Drive or import Timeline in phone app.")

        // Android Auto enforces a maximum of 6 items per list while driving
        trips.take(6).forEach { trip ->
            val miles = trip.verifiedDistanceMiles ?: trip.rawDistanceMiles
            listBuilder.addItem(
                Row.Builder()
                    .setTitle(
                        String.format(
                            Locale.US,
                            "%s • %.1f mi (%s)",
                            trip.classification.name,
                            miles,
                            trip.endLabel.take(18)
                        )
                    )
                    .addText(
                        String.format(
                            Locale.US,
                            "IRS $%.2f • %.1f mi/kWh • Tap to toggle Biz/Personal",
                            trip.irsDeductionValueUsd,
                            trip.efficiencyMiPerKwh
                        )
                    )
                    .setOnClickListener { toggleTripClassification(trip) }
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setTitle("Recent Trips (Tap to Reclassify)")
            .setHeaderAction(Action.BACK)
            .setSingleList(listBuilder.build())
            .build()
    }
}

/**
 * Screen 3: Saved EV Charger Stations & Weekday TOU Peak Charging Guard.
 */
class OverBoltAutoChargersScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val database = OverBoltDatabase.getInstance(carContext)
    private var stations: List<ChargerStationEntity> = emptyList()
    private var sessions: List<ChargeSessionEntity> = emptyList()
    private var touRates: List<UtilityTouRateEntity> = emptyList()
    private var isLoading = true

    init {
        lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                stations = database.dao().getChargerStationsOnce()
                sessions = database.dao().getAllChargeSessionsOnce()
                touRates = database.dao().getAllTouRatesOnce()
            }
            isLoading = false
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        if (isLoading) {
            return ListTemplate.Builder()
                .setTitle("EV Chargers & TOU Guard")
                .setHeaderAction(Action.BACK)
                .setLoading(true)
                .build()
        }

        val tou = OverBoltDriverSafetyAndCareEngine.evaluateTouPeakChargingGuard(
            touRates = touRates,
            isCurrentlyCharging = OverBoltCarSharedBus.latestTelemetry.value.isChargerPluggedIn
        )

        val listBuilder = ItemList.Builder()
        listBuilder.addItem(
            Row.Builder()
                .setTitle(tou.activeWindowLabel)
                .addText(tou.recommendation)
                .build()
        )

        stations.take(5).forEach { st ->
            val rateStr = if (st.isFreeCharging) "FREE ($0.00/kWh)" else String.format(Locale.US, "$%.3f/kWh", st.defaultCostPerKwhUsd)
            listBuilder.addItem(
                Row.Builder()
                    .setTitle(st.stationName)
                    .addText("${st.networkName} • $rateStr • Max ${String.format(Locale.US, "%.1f", st.observedMaxKw)} kW")
                    .build()
            )
        }

        if (stations.isEmpty()) {
            listBuilder.addItem(
                Row.Builder()
                    .setTitle("Total Logged Charge Sessions: ${sessions.size}")
                    .addText("Add favorite L2 / DCFC stations in the phone Charging tab.")
                    .build()
            )
        }

        return ListTemplate.Builder()
            .setTitle("EV Chargers & TOU Guard")
            .setHeaderAction(Action.BACK)
            .setSingleList(listBuilder.build())
            .build()
    }
}

/**
 * Screen 4: ESP32-S3 T-SIM7670G Remote Fob & Blizzard Controls directly from the Bolt dash.
 */
class OverBoltAutoEsp32Screen(carContext: CarContext) : Screen(carContext) {

    private val preferences = OverBoltPreferences(carContext)
    private val externalApis = WeatherFrostAndExternalApisClient()

    private fun fireEsp32Command(endpoint: String, label: String) {
        CarToast.makeText(carContext, "Sending $label...", CarToast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val s = withContext(Dispatchers.IO) { preferences.settingsFlow.first() }
            val result = externalApis.sendEsp32BridgeCommand(
                esp32BaseUrl = s.esp32BridgeBaseUrl,
                endpointPath = endpoint,
                esp32AuthToken = s.esp32AuthToken
            )
            CarToast.makeText(carContext, "$label: ${result.message}", CarToast.LENGTH_LONG).show()
        }
    }

    override fun onGetTemplate(): Template {
        val list = ItemList.Builder()
            .addItem(
                Row.Builder()
                    .setTitle("Remote Climate Start (20 Min)")
                    .addText("Sends /api/remote-start to LILYGO T-SIM7670G-S3")
                    .setOnClickListener { fireEsp32Command("/api/remote-start", "Remote Climate Start") }
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("2-Cycle Blizzard Defrost (40 Min)")
                    .addText("Runs Cycle 1 now + queues Cycle 2 at 19 min (/api/blizzard-cycle)")
                    .setOnClickListener { fireEsp32Command("/api/blizzard-cycle", "2-Cycle Blizzard") }
                    .build()
            )
            .addItem(
                Row.Builder()
                    .setTitle("Lost-Key Loaner Unlock (25s Start)")
                    .addText("Unlocks & enables 25s start authorization (/api/loaner-unlock)")
                    .setOnClickListener { fireEsp32Command("/api/loaner-unlock", "Loaner Unlock") }
                    .build()
            )
            .build()

        return ListTemplate.Builder()
            .setTitle("ESP32-S3 Remote Controls")
            .setHeaderAction(Action.BACK)
            .setSingleList(list)
            .build()
    }
}

/**
 * =========================================================================================
 * Screen 5: 2021 BOLT EV 10.2" DASH VIDEO THEATER (`NavigationTemplate` + `SurfaceCallback`)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Android Auto hands this screen a live hardware `android.view.Surface` (881x451 px on your Bolt EV).
 *   - MODE A (Phone Mirror Armed): Renders your OnePlus 13 screen (including the signed-in native
 *     YouTube App!) straight onto the Bolt EV dash via `MediaProjection`!
 *   - MODE B (Zero-Permission Embedded Web Theater): If Phone Mirror isn't armed yet, spins up a
 *     `VirtualDisplay` + `Presentation` WebView directly on the Bolt's `Surface` loaded with
 *     YouTube (or your selected URL from the Media tab), forwarding dash taps & scrolls cleanly!
 *   - SAFETY INTERLOCK: If "Auto Audio-Only Above 5 mph" is ON and live Bolt OBD speed > 5 mph,
 *     the video surface masks cleanly to a dark safety banner while audio keeps playing over Bluetooth.
 */
class OverBoltAutoVideoScreen(carContext: CarContext) : Screen(carContext), DefaultLifecycleObserver {

    private val preferences = OverBoltPreferences(carContext)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var currentSurfaceContainer: SurfaceContainer? = null
    private var embeddedVirtualDisplay: VirtualDisplay? = null
    private var embeddedPresentation: DashWebPresentation? = null
    private var autoAudioOnlyWhenDriving: Boolean = true
    private var isDrivingBlocked: Boolean = false
    private var busJob: Job? = null

    init {
        lifecycle.addObserver(this)
    }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            OverBoltDebugLogger.logTheater(
                "AA_SURFACE_AVAIL",
                "Bolt EV Surface ready: ${surfaceContainer.width}x${surfaceContainer.height} dpi=${surfaceContainer.dpi}"
            )
            currentSurfaceContainer = surfaceContainer
            mainHandler.post { bindSurfaceRenderer(surfaceContainer) }
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            OverBoltDebugLogger.logTheater("AA_SURFACE_DESTROYED", "Bolt EV Surface released")
            currentSurfaceContainer = null
            mainHandler.post { releaseAllRenderers() }
        }

        override fun onClick(x: Float, y: Float) {
            // Forward touch taps on the Bolt EV 10.2" dash straight into the embedded WebView!
            mainHandler.post { embeddedPresentation?.dispatchTap(x, y) }
        }

        override fun onScroll(distanceX: Float, distanceY: Float) {
            mainHandler.post { embeddedPresentation?.dispatchScroll(distanceX, distanceY) }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        runCatching {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("AA_SURFACE_CB_ERR", "setSurfaceCallback failed: ${err.message}")
        }

        busJob?.cancel()
        busJob = lifecycleScope.launch {
            autoAudioOnlyWhenDriving = withContext(Dispatchers.IO) {
                preferences.settingsFlow.first().theaterAutoAudioOnlyWhenDriving
            }
            launch {
                OverBoltDashVideoBus.isPhoneMirrorArmed.collect {
                    val sc = currentSurfaceContainer
                    if (sc != null) mainHandler.post { bindSurfaceRenderer(sc) }
                    invalidate()
                }
            }
            launch {
                OverBoltDashVideoBus.activeDashUrl.collect { url ->
                    mainHandler.post { embeddedPresentation?.loadUrl(url) }
                }
            }
            launch {
                OverBoltCarSharedBus.latestTelemetry.collect { t ->
                    val blockedNow = autoAudioOnlyWhenDriving && t.speedMph > 5.0
                    if (blockedNow != isDrivingBlocked) {
                        isDrivingBlocked = blockedNow
                        val sc = currentSurfaceContainer
                        if (sc != null) mainHandler.post { bindSurfaceRenderer(sc) }
                        invalidate()
                    }
                }
            }
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        busJob?.cancel()
        busJob = null
        mainHandler.post { releaseAllRenderers() }
        runCatching {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
        }
    }

    private fun bindSurfaceRenderer(sc: SurfaceContainer) {
        val surface = sc.surface ?: return
        if (!surface.isValid) return
        val w = sc.width.coerceAtLeast(480)
        val h = sc.height.coerceAtLeast(240)
        val dpi = sc.dpi.coerceIn(120, 320)

        releaseAllRenderers()

        // 1. Parked-only driving safety interlock (>5 mph)
        if (isDrivingBlocked) {
            drawDrivingSafetyCanvas(surface, w, h)
            return
        }

        // 2. Mode A: Live Phone / Signed-In YouTube App Mirroring (if armed in phone Media tab)
        if (OverBoltDashVideoBus.attachMirrorToSurface(surface, w, h, dpi)) {
            return
        }

        // 3. Mode B: Zero-Permission Built-In WebView Theater directly on the Bolt EV Surface!
        runCatching {
            val dm = carContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val vd = dm.createVirtualDisplay(
                "OverBoltDashTheater",
                w,
                h,
                dpi,
                surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
            )
            embeddedVirtualDisplay = vd
            val pres = DashWebPresentation(carContext, vd.display, OverBoltDashVideoBus.activeDashUrl.value)
            pres.show()
            embeddedPresentation = pres
            OverBoltDebugLogger.logTheater("AA_WEB_THEATER_OK", "Mounted WebView Presentation (${w}x${h}) on Bolt EV Surface")
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("AA_WEB_THEATER_FAIL", "Presentation mount failed: ${err.message}")
            drawFallbackInfoCanvas(surface, w, h, "Tap 'Cast YouTube to Bolt Dash' on phone\nto mirror signed-in YouTube here!")
        }
    }

    private fun releaseAllRenderers() {
        OverBoltDashVideoBus.detachDashSurface()
        runCatching { embeddedPresentation?.dismiss() }
        embeddedPresentation = null
        runCatching { embeddedVirtualDisplay?.release() }
        embeddedVirtualDisplay = null
    }

    private fun drawDrivingSafetyCanvas(surface: Surface, w: Int, h: Int) {
        drawFallbackInfoCanvas(
            surface,
            w,
            h,
            "AUDIO ONLY - VEHICLE MOVING\nSpeed >5 mph — Video Paused Over Bolt Speakers"
        )
    }

    private fun drawFallbackInfoCanvas(surface: Surface, w: Int, h: Int, message: String) {
        runCatching {
            val canvas = surface.lockCanvas(null) ?: return
            canvas.drawColor(AndroidColor.parseColor("#0B0F14"))
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#00E5FF")
                textSize = (h * 0.085f).coerceIn(22f, 40f)
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.parseColor("#E6EDF3")
                textSize = (h * 0.055f).coerceIn(16f, 26f)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("OverBolt OS • 2021 Bolt EV Dash Theater", w / 2f, h * 0.36f, titlePaint)
            val lines = message.split("\n")
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, w / 2f, h * 0.52f + idx * (bodyPaint.textSize * 1.45f), bodyPaint)
            }
            surface.unlockCanvasAndPost(canvas)
        }
    }

    override fun onGetTemplate(): Template {
        val mirrorActive = OverBoltDashVideoBus.isPhoneMirrorArmed.value
        val stripBuilder = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(if (mirrorActive) "Mirror Live" else "Play/Pause")
                    .setOnClickListener {
                        if (mirrorActive) {
                            CarToast.makeText(carContext, "Mirroring phone screen — control video in YouTube app", CarToast.LENGTH_SHORT).show()
                        } else {
                            mainHandler.post { embeddedPresentation?.togglePlayPause() }
                        }
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("YouTube")
                    .setOnClickListener {
                        OverBoltDashVideoBus.setActiveUrl("https://m.youtube.com")
                        mainHandler.post { embeddedPresentation?.loadUrl("https://m.youtube.com") }
                        CarToast.makeText(carContext, "Loaded YouTube on Bolt Dash", CarToast.LENGTH_SHORT).show()
                    }
                    .build()
            )
            .addAction(
                Action.Builder()
                    .setTitle("Back")
                    .setOnClickListener { screenManager.pop() }
                    .build()
            )

        return NavigationTemplate.Builder()
            .setActionStrip(stripBuilder.build())
            .build()
    }
}

/**
 * Lightweight `Presentation` hosting a dark hardware-accelerated WebView directly inside
 * Android Auto's VirtualDisplay `Surface` so YouTube renders natively on the Bolt EV 10.2" dash.
 */
private class DashWebPresentation(
    context: Context,
    display: Display,
    private val initialUrl: String
) : Presentation(context, display) {

    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val wv = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(AndroidColor.parseColor("#0B0F14"))
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            CarTheaterWebViewConfigurator.configure(this, softwareProjectionFix = false)
            loadUrl(initialUrl)
        }
        webView = wv
        setContentView(wv)
    }

    fun loadUrl(url: String) {
        webView?.loadUrl(url)
    }

    fun togglePlayPause() {
        webView?.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(v){if(v.paused)v.play();else v.pause();}})();",
            null
        )
    }

    fun dispatchTap(x: Float, y: Float) {
        val wv = webView ?: return
        val now = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 40L, MotionEvent.ACTION_UP, x, y, 0)
        wv.dispatchTouchEvent(down)
        wv.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    fun dispatchScroll(distanceX: Float, distanceY: Float) {
        webView?.scrollBy(distanceX.toInt(), distanceY.toInt())
    }

    override fun onStop() {
        runCatching { webView?.destroy() }
        webView = null
        super.onStop()
    }
}
