package com.example.overbolt.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.theater.*
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.TelemetryStatTile
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

/**
 * =========================================================================================
 * CAR DISPLAY VIDEO THEATER (YOUTUBE, STREAMING & LOCAL VIDEO + LAG & A/V SYNC TUNER)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Designed specifically for your 2021 Chevrolet Bolt EV 10.2" dash (via AAWireless TWO+
 * Developer Mode + Android 15+ CAR_LAUNCHER, or secondary external Display Presentation):
 *   - 1-Tap Streaming Chips: YouTube, YT Music, Plex, Twitch, Tubi, Pluto TV, Netflix, Hulu,
 *     Custom URL, OR zero-permission Local Video Picker (MP4/MKV on your 512GB OnePlus 13!).
 *   - Live Lag Telemetry: Polls dropped video frames & buffer health every 2 seconds directly
 *     from the HTML5 video player, with a 1-Tap "Auto-Fix Lag" button!
 *   - Real Audio/Video Sync Adjustment (-1000 ms to +1000 ms) + Volume Boost (100%–150%) +
 *     Quality Downscaler (720p / 480p Low-Lag / 360p Ultra-Low / Audio-Only Zero-Lag Mode) +
 *     Software Projection Layer Toggle (fixes black-screen video over wireless dongles).
 *   - OBD2 Driving Safety Interlock: Automatically switches to Audio-Only when the Bolt shifts
 *     out of Park / exceeds 5 mph (while keeping podcast/YouTube audio playing cleanly!).
 */
@Composable
fun CarTheaterScreen(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()

    val projectionManager = remember(context) { CarDisplayProjectionManager(context) }
    var detectedDisplays by remember { mutableStateOf(projectionManager.listAvailableDisplays()) }
    var isExternalProjecting by remember { mutableStateOf(false) }
    val runningOnCarScreen = remember(context) { projectionManager.isCurrentActivityOnCarDisplay(context) }

    var currentUrl by remember(settings.theaterLastUrl) { mutableStateOf(settings.theaterLastUrl) }
    var urlInputDraft by remember(settings.theaterLastUrl) { mutableStateOf(settings.theaterLastUrl) }
    var localVideoUri by remember { mutableStateOf<Uri?>(null) }

    var audioDelayMs by remember(settings.theaterAudioDelayMs) { mutableIntStateOf(settings.theaterAudioDelayMs) }
    var audioGainPct by remember(settings.theaterAudioGainPercent) { mutableIntStateOf(settings.theaterAudioGainPercent.coerceIn(100, 150)) }
    var qualityMode by remember(settings.theaterQualityMode) {
        mutableStateOf(TheaterQualityMode.fromKey(settings.theaterQualityMode))
    }
    var softwareFix by remember(settings.theaterSoftwareProjectionFix) {
        mutableStateOf(settings.theaterSoftwareProjectionFix)
    }
    var playbackRate by remember { mutableFloatStateOf(1.0f) }
    var isFullscreenPlayer by remember { mutableStateOf(false) }
    var showFullDashSplitDialog by remember { mutableStateOf(false) }
    var lagMetrics by remember { mutableStateOf(TheaterLagMetrics()) }

    val isDashMirrorArmed by OverBoltDashVideoBus.isPhoneMirrorArmed.collectAsStateWithLifecycle()
    val isDashSurfaceAttached by OverBoltDashVideoBus.isDashSurfaceAttached.collectAsStateWithLifecycle()
    val dashMirrorStatus by OverBoltDashVideoBus.statusLine.collectAsStateWithLifecycle()

    // Android MediaProjection consent launcher for live YouTube App -> 2021 Bolt EV 10.2" Dash Mirroring!
    val dashMirrorLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            OverBoltDebugLogger.logTheater("MIRROR_GRANTED", "User approved MediaProjection for Bolt EV dash")
            DashProjectionService.startMirroring(context, result.resultCode, result.data!!)
            viewModel.postStatus("Bolt Dash Mirror ARMED! Tap 'Dash Video Theater' on your Bolt EV screen, then open YouTube!")
        } else {
            OverBoltDebugLogger.logTheater("MIRROR_CANCELLED", "User cancelled MediaProjection screen capture prompt")
            viewModel.postStatus("Dash screen mirroring cancelled.")
        }
    }

    /**
     * Opens any URL (such as YouTube) in an Android Chrome Custom Tab, explicitly targeting
     * Chrome (or the phone's installed Custom Tabs browser) so Android 12+ App Links do NOT
     * hijack https://m.youtube.com into the native YouTube app unexpectedly.
     */
    fun openInSignedInChromeTab(url: String, label: String) {
        OverBoltDebugLogger.logUiPress("OPEN_CHROME_CUSTOM_TAB", "label=$label url=$url")
        runCatching {
            val preferredBrowsers = listOf(
                "com.android.chrome",
                "com.chrome.beta",
                "com.brave.browser",
                "com.sec.android.app.sbrowser",
                "org.mozilla.firefox"
            )
            val customTabsPkg = CustomTabsClient.getPackageName(context, preferredBrowsers, false)
                ?: CustomTabsClient.getPackageName(context, null)
            val darkParams = CustomTabColorSchemeParams.Builder()
                .setToolbarColor(0xFF0B0F14.toInt())
                .build()
            val customTabsIntent = CustomTabsIntent.Builder()
                .setDefaultColorSchemeParams(darkParams)
                .setShowTitle(true)
                .setUrlBarHidingEnabled(true)
                .build()
            if (!customTabsPkg.isNullOrBlank()) {
                // Targeting Chrome directly bypasses YouTube App Links hijack!
                customTabsIntent.intent.setPackage(customTabsPkg)
            }
            customTabsIntent.launchUrl(context, Uri.parse(url))
            OverBoltDebugLogger.logTheater("CHROME_TAB_OK", "Launched Chrome Custom Tab (pkg=$customTabsPkg) for $url")
            viewModel.postStatus("Opened $label in Chrome (signed-in phone Google account).")
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("CHROME_TAB_FAIL", "Fallback to browser intent: ${err.message}")
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            viewModel.postStatus("Opened $label in your phone's browser.")
        }
    }

    /** Launches the native YouTube app already installed and signed in on your OnePlus 13. */
    fun openNativeYouTubeApp() {
        OverBoltDebugLogger.logUiPress("OPEN_NATIVE_YOUTUBE_APP", "Launching com.google.android.youtube")
        val launch = context.packageManager.getLaunchIntentForPackage("com.google.android.youtube")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://m.youtube.com"))
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(launch)
            OverBoltDebugLogger.logTheater("NATIVE_YT_OK", "Launched native YouTube app")
            viewModel.postStatus("Launched native YouTube app (uses your phone's Google account).")
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("NATIVE_YT_FAIL", "Error: ${err.message}")
            viewModel.postStatus("Could not launch YouTube app: ${err.message}")
        }
    }

    /** Opens Android's built-in Cast / Wireless Display picker (Miracast / Chromecast / External TV). */
    fun openAndroidCastSettings() {
        OverBoltDebugLogger.logUiPress("OPEN_ANDROID_CAST_SETTINGS", "Opening Settings.ACTION_CAST_SETTINGS")
        runCatching {
            context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            OverBoltDebugLogger.logTheater("CAST_SETTINGS_OK", "Opened Android Wireless Cast settings")
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("CAST_SETTINGS_FAIL", "Error: ${err.message}")
            viewModel.postStatus("Open Quick Settings -> Screencast on your OnePlus 13 to cast wirelessly.")
        }
    }

    val passengerRightSplitEnabled = settings.theaterPassengerRightSplitEnabled
    var splitRatioDraft by remember(settings.theaterPassengerSplitRatioPercent) {
        mutableIntStateOf(settings.theaterPassengerSplitRatioPercent.coerceIn(35, 65))
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Auto-hiding on-screen video HUD overlay (Play/Pause, Like, Dislike, Watch Later)
    var showVideoHudOverlay by remember { mutableStateOf(true) }
    var hudInteractionTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(showVideoHudOverlay, hudInteractionTick) {
        if (showVideoHudOverlay) {
            delay(4_000L)
            showVideoHudOverlay = false
        }
    }

    fun triggerYouTubeOverlayAction(action: String) {
        hudInteractionTick++
        showVideoHudOverlay = true
        webViewRef?.evaluateJavascript(CarTheaterJsBridge.buildYouTubeActionScript(action)) { raw ->
            val msg = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"")
            if (!msg.isNullOrBlank() && msg != "null") {
                viewModel.postStatus(msg)
            }
        }
    }

    // Safety interlock: if Bolt is moving (>5 mph) and auto-audio-only is enabled, force Audio-Only
    val drivingSafetyTriggered = settings.theaterAutoAudioOnlyWhenDriving &&
        (telemetry.speedMph > 5.0 || (telemetry.gearPosition != "P" && telemetry.speedMph > 2.0))
    val effectiveQualityMode = if (drivingSafetyTriggered) TheaterQualityMode.AUDIO_ONLY else qualityMode

    // Zero-permission Local Video File Picker (MP4/MKV/WEBM stored on your 512GB OnePlus 13)
    val localVideoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            localVideoUri = uri
            viewModel.postStatus("Loaded local video file from device storage (zero-lag offline playback).")
        }
    }

    // Apply live Web Audio A/V Sync Delay, Gain Boost & Quality Tuning whenever controls change
    LaunchedEffect(audioDelayMs, audioGainPct, effectiveQualityMode, playbackRate, webViewRef) {
        val script = CarTheaterJsBridge.buildApplyTuningScript(
            audioDelayMs = audioDelayMs,
            audioGainPercent = audioGainPct,
            qualityMode = effectiveQualityMode,
            playbackRate = playbackRate
        )
        webViewRef?.evaluateJavascript(script, null)
        if (isExternalProjecting) {
            projectionManager.updateProjectedTuning(script)
        }
    }

    // Poll real dropped-frame & buffer lag telemetry every 2 seconds while WebView is active
    LaunchedEffect(webViewRef, localVideoUri) {
        while (true) {
            delay(2000L)
            val wv = webViewRef
            if (wv != null && localVideoUri == null) {
                wv.evaluateJavascript(CarTheaterJsBridge.buildPollLagMetricsScript()) { raw ->
                    runCatching {
                        val unquoted = raw?.trim()?.removeSurrounding("\"")?.replace("\\\"", "\"") ?: return@runCatching
                        if (unquoted.startsWith("{")) {
                            val obj = JSONObject(unquoted)
                            val total = obj.optInt("total", 0)
                            val dropped = obj.optInt("dropped", 0)
                            val pct = if (total > 0) (dropped.toDouble() / total) * 100.0 else 0.0
                            lagMetrics = TheaterLagMetrics(
                                isPlaying = obj.optBoolean("playing", false),
                                totalFrames = total,
                                droppedFrames = dropped,
                                dropPercent = pct,
                                bufferedAheadSec = obj.optDouble("buf", 0.0),
                                videoWidth = obj.optInt("w", 0),
                                videoHeight = obj.optInt("h", 0),
                                playbackRate = obj.optDouble("rate", 1.0),
                                currentTimeSec = obj.optDouble("t", 0.0)
                            )
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            projectionManager.stopExternalProjection()
        }
    }

    fun navigateToUrl(rawInput: String) {
        val normalized = rawInput.trim().let {
            if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it"
        }
        localVideoUri = null
        currentUrl = normalized
        urlInputDraft = normalized
        OverBoltDashVideoBus.setActiveUrl(normalized)
        webViewRef?.loadUrl(normalized)
        if (isExternalProjecting) projectionManager.navigateProjectedUrl(normalized)
        viewModel.updateSettings { it.copy(theaterLastUrl = normalized) }
    }

    fun persistTuning(
        newDelay: Int = audioDelayMs,
        newGain: Int = audioGainPct,
        newQuality: TheaterQualityMode = qualityMode,
        newSwFix: Boolean = softwareFix
    ) {
        audioDelayMs = newDelay
        audioGainPct = newGain
        qualityMode = newQuality
        softwareFix = newSwFix
        viewModel.updateSettings {
            it.copy(
                theaterAudioDelayMs = newDelay,
                theaterAudioGainPercent = newGain,
                theaterQualityMode = newQuality.key,
                theaterSoftwareProjectionFix = newSwFix
            )
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. HEADER & CAR DISPLAY PROJECTION STATUS BAR
        item {
            CockpitCard(borderColor = if (runningOnCarScreen || isExternalProjecting) RegenEmerald else BoltElectricCyan.copy(alpha = 0.6f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Car Display Video Theater", style = MaterialTheme.typography.titleLarge, color = BoltElectricCyan)
                        Text(
                            text = when {
                                runningOnCarScreen -> "Running natively on Car Dash Display (CAR_LAUNCHER active!)"
                                isExternalProjecting -> "Projecting full-screen to External Car Display"
                                else -> "Ready for 2021 Bolt 10.2\" Dash (AAWireless TWO+ Dev Mode / External Display)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (runningOnCarScreen || isExternalProjecting) RegenEmerald else CockpitTextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) ArbitrageGoldDark else BoltCyanContainer,
                        border = BorderStroke(1.dp, if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) ArbitrageGold else BoltElectricCyan)
                    ) {
                        Text(
                            text = effectiveQualityMode.shortBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) ArbitrageGold else BoltElectricCyan,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(126.dp)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_car_theater_split),
                        contentDescription = "2021 Bolt EV dash split-screen preview with navigation left and passenger video right",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, CarbonObsidian.copy(alpha = 0.72f))
                                )
                            )
                    )
                    Text(
                        text = if (passengerRightSplitEnabled) "RIGHT-SIDE KID SPLIT ARMED • MAPS LEFT / VIDEO RIGHT"
                        else "10.2\" BOLT DASH THEATER • PASSENGER SPLIT & LIP-SYNC READY",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (passengerRightSplitEnabled) RegenEmerald else BoltElectricCyan,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                    )
                }

                // PRIMARY 10.2" BOLT EV DASH VIDEO MIRRORING BUTTON (PLAYS SIGNED-IN YOUTUBE ON ANDROID AUTO!)
                Button(
                    onClick = {
                        OverBoltDebugLogger.logUiPress("CAST_TO_BOLT_DASH_AA", "isArmed=$isDashMirrorArmed")
                        if (isDashMirrorArmed) {
                            DashProjectionService.stopMirroring(context)
                            viewModel.postStatus("Stopped Bolt Dash screen mirroring.")
                        } else {
                            val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                            if (mgr != null) {
                                dashMirrorLauncher.launch(mgr.createScreenCaptureIntent())
                            } else {
                                viewModel.postStatus("Screen mirroring service unavailable on this device.")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDashMirrorArmed) FaultCrimson else BoltElectricCyan,
                        contentColor = if (isDashMirrorArmed) CockpitTextPrimary else CarbonObsidian
                    ),
                    modifier = Modifier.fillMaxWidth().height(50.dp).testTag("theater_cast_bolt_dash_btn")
                ) {
                    Icon(
                        imageVector = if (isDashMirrorArmed) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                        contentDescription = "Cast to Bolt Dash",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isDashMirrorArmed) "Stop Bolt 10.2\" Dash Mirror" else "Cast YouTube to Bolt 10.2\" Dash",
                        maxLines = 1
                    )
                }

                // SIGNED-IN YOUTUBE LAUNCHERS (USES YOUR PHONE'S EXISTING GOOGLE ACCOUNT!)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { openInSignedInChromeTab("https://m.youtube.com", "YouTube") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = RegenEmerald,
                            contentColor = CarbonObsidian
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1.3f).height(48.dp).testTag("theater_chrome_tab_yt_btn")
                    ) {
                        Icon(Icons.Default.AccountCircle, contentDescription = "Signed In YouTube", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("YouTube (Chrome)", maxLines = 1)
                    }

                    FilledTonalButton(
                        onClick = { openNativeYouTubeApp() },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(0.95f).height(48.dp).testTag("theater_open_yt_app_btn")
                    ) {
                        Icon(Icons.Default.PlayCircle, contentDescription = "YouTube App", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("YT App", maxLines = 1)
                    }
                }

                // SECONDARY DISPLAY PROJECTION / WIRELESS CAST / LOCAL VIDEO ROW (COMPACT PADDING — ZERO CLIPPING!)
                val hasPhysicalExternal = detectedDisplays.any {
                    !it.isDefaultPhoneScreen && !projectionManager.isAndroidAutoVirtualDisplayName(it.name)
                }
                val hasAndroidAutoVirtual = detectedDisplays.any {
                    !it.isDefaultPhoneScreen && projectionManager.isAndroidAutoVirtualDisplayName(it.name)
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = {
                            OverBoltDebugLogger.logUiPress("PROJECT_EXTERNAL_DISPLAY", "hasPhysical=$hasPhysicalExternal hasAA=$hasAndroidAutoVirtual")
                            if (isExternalProjecting) {
                                projectionManager.stopExternalProjection()
                                isExternalProjecting = false
                                viewModel.postStatus("Stopped external display projection.")
                            } else {
                                detectedDisplays = projectionManager.listAvailableDisplays()
                                val (ok, msg) = projectionManager.startExternalProjection(
                                    url = currentUrl,
                                    softwareProjectionFix = softwareFix,
                                    passengerRightSplitEnabled = passengerRightSplitEnabled,
                                    passengerSplitRatioPercent = splitRatioDraft
                                )
                                isExternalProjecting = ok
                                viewModel.postStatus(msg)
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("project_to_car_display_btn")
                    ) {
                        Icon(
                            imageVector = if (isExternalProjecting) Icons.Default.CastConnected else Icons.Default.Tv,
                            contentDescription = "USB-C / HDMI Display",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isExternalProjecting) "Stop" else "HDMI", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { openAndroidCastSettings() },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("theater_wireless_cast_btn")
                    ) {
                        Icon(Icons.Default.Cast, contentDescription = "Wireless Cast", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cast", maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            OverBoltDebugLogger.logUiPress("PICK_LOCAL_MP4", "Opening Android document picker for video/*")
                            localVideoPicker.launch(arrayOf("video/*"))
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("pick_local_video_btn")
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = "Pick Local Video", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("MP4", maxLines = 1)
                    }
                }

                // Live Bolt Dash Mirror / Android Auto Surface Status Card
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (isDashMirrorArmed || isDashSurfaceAttached) RegenEmeraldDark else BoltCyanContainer,
                    border = BorderStroke(
                        1.dp,
                        if (isDashMirrorArmed || isDashSurfaceAttached) RegenEmerald else BoltElectricCyan.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Bolt 10.2\" Dash Theater: $dashMirrorStatus — Open OverBolt OS on Android Auto -> tap 'Dash Video Theater (Parked)' to view live YouTube right on your Bolt screen!",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDashMirrorArmed || isDashSurfaceAttached) RegenEmerald else BoltElectricCyan,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Text(
                    text = "Detected Displays (${detectedDisplays.size}): " +
                        detectedDisplays.joinToString(" • ") { "${it.name} (${it.widthPx}x${it.heightPx})" },
                    style = MaterialTheme.typography.labelSmall,
                    color = CockpitTextDim
                )
            }
        }

        // 1B. DRIVING SAFETY INTERLOCK & PASSENGER RIGHT-SIDE SPLIT CONTROLS
        item {
            CockpitCard(
                borderColor = if (passengerRightSplitEnabled) RegenEmerald.copy(alpha = 0.75f) else HairlineSlateBorder
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Splitscreen, contentDescription = "Driving and Split Controls", tint = BoltElectricCyan)
                    Text("Driving Safety & Kid Right-Split", style = MaterialTheme.typography.titleMedium)
                }

                // Toggle 1: Enable / Disable Automatic OBD2 Driving Safety Interlock (> 5 mph)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Auto Audio-Only Above 5 mph", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (settings.theaterAutoAudioOnlyWhenDriving) {
                                "ON — OBD2 speed > 5 mph masks video automatically (audio continues)"
                            } else {
                                "OFF — Passenger/kid video stays visible while vehicle is moving"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settings.theaterAutoAudioOnlyWhenDriving) ArbitrageGold else RegenEmerald
                        )
                    }
                    Switch(
                        checked = settings.theaterAutoAudioOnlyWhenDriving,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(theaterAutoAudioOnlyWhenDriving = enabled) }
                            viewModel.postStatus(
                                if (enabled) "OBD2 5 mph driving safety interlock ENABLED."
                                else "OBD2 5 mph driving safety interlock DISABLED (passenger viewing mode)."
                            )
                        },
                        modifier = Modifier.testTag("theater_drive_safety_switch")
                    )
                }

                HorizontalDivider(color = HairlineSlateBorder)

                // Toggle 2: Force Video strictly onto the Right Half while Google Maps displays on the Left
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Force Video Right • Google Maps Left", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Pins Google Maps to the driver's left side and locks video strictly to the right passenger side for your kid.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextDim
                        )
                    }
                    Switch(
                        checked = passengerRightSplitEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(theaterPassengerRightSplitEnabled = enabled) }
                            if (isExternalProjecting) {
                                val (ok, msg) = projectionManager.startExternalProjection(
                                    url = currentUrl,
                                    softwareProjectionFix = softwareFix,
                                    passengerRightSplitEnabled = enabled,
                                    passengerSplitRatioPercent = splitRatioDraft
                                )
                                isExternalProjecting = ok
                                viewModel.postStatus(msg)
                            } else {
                                viewModel.postStatus(
                                    if (enabled) "Right-Side Kid Split ON: Google Maps on Left, Video locked to Right."
                                    else "Right-Side Split OFF: Full-width Theater restored."
                                )
                            }
                        },
                        modifier = Modifier.testTag("theater_right_split_switch")
                    )
                }

                if (passengerRightSplitEnabled) {
                    // Passenger Video Width Ratio Slider (35%..65%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Maps Left / Video Right Split", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = "Maps ${100 - splitRatioDraft}% | Video ${splitRatioDraft}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = RegenEmerald
                        )
                    }
                    Slider(
                        value = splitRatioDraft.toFloat(),
                        onValueChange = { raw ->
                            splitRatioDraft = ((raw / 5f).roundToInt() * 5).coerceIn(35, 65)
                        },
                        onValueChangeFinished = {
                            viewModel.updateSettings { it.copy(theaterPassengerSplitRatioPercent = splitRatioDraft) }
                            if (isExternalProjecting) {
                                val (ok, msg) = projectionManager.startExternalProjection(
                                    url = currentUrl,
                                    softwareProjectionFix = softwareFix,
                                    passengerRightSplitEnabled = true,
                                    passengerSplitRatioPercent = splitRatioDraft
                                )
                                isExternalProjecting = ok
                                viewModel.postStatus(msg)
                            }
                        },
                        valueRange = 35f..65f,
                        modifier = Modifier.fillMaxWidth().testTag("theater_split_ratio_slider")
                    )

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showFullDashSplitDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RegenEmerald,
                                contentColor = CarbonObsidian
                            ),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("theater_full_dash_split_btn")
                        ) {
                            Icon(Icons.Default.OpenInFull, contentDescription = "Full Dash Split", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Full-Dash Split", maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = {
                                val mapsIntent = Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("https://www.google.com/maps")
                                ).apply {
                                    setPackage("com.google.android.apps.maps")
                                    addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching {
                                    context.startActivity(mapsIntent)
                                    viewModel.postStatus("Launched native Google Maps in Android Multi-Window split!")
                                }.onFailure {
                                    val webFallback = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://www.google.com/maps")
                                    ).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching { context.startActivity(webFallback) }
                                    viewModel.postStatus("Opened Google Maps side-by-side (use built-in Left Maps pane anytime).")
                                }
                            },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("theater_launch_adjacent_maps_btn")
                        ) {
                            Icon(Icons.Default.Map, contentDescription = "Native Google Maps Split", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Native Maps", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 2. DRIVING SAFETY INTERLOCK BANNER
        if (drivingSafetyTriggered) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = ArbitrageGoldDark,
                    border = BorderStroke(1.dp, ArbitrageGold),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.DirectionsCar, contentDescription = "Driving Audio Only", tint = ArbitrageGold)
                        Text(
                            text = "VEHICLE IN MOTION (${telemetry.speedMph.toInt()} mph) — Video masked automatically; audio continues over Bolt speakers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ArbitrageGold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                viewModel.updateSettings { it.copy(theaterAutoAudioOnlyWhenDriving = false) }
                                viewModel.postStatus("Disabled 5 mph safety interlock for passenger viewing.")
                            },
                            modifier = Modifier.testTag("theater_disable_interlock_inline_btn")
                        ) {
                            Text("Turn Off", color = ArbitrageGold, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        // 3. 1-TAP VIDEO SERVICE LAUNCHERS (YOUTUBE, PLEX, TWITCH, TUBI, NETFLIX, ETC.)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CarTheaterCatalog.presets.forEach { preset ->
                    val isSelected = localVideoUri == null && currentUrl.contains(preset.url.removePrefix("https://"), ignoreCase = true)
                    FilterChip(
                        selected = isSelected,
                        onClick = { navigateToUrl(preset.url) },
                        label = { Text(preset.label, style = MaterialTheme.typography.labelLarge) },
                        leadingIcon = {
                            Icon(Icons.Default.PlayCircle, contentDescription = preset.label, modifier = Modifier.size(16.dp))
                        },
                        modifier = Modifier.testTag("theater_preset_${preset.id}")
                    )
                }
            }
        }

        // 4. CUSTOM URL BAR & QUICK TRANSPORT CONTROLS
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = urlInputDraft,
                    onValueChange = { urlInputDraft = it },
                    label = { Text("YouTube or Any Video URL") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("theater_url_input")
                )
                Button(
                    onClick = { navigateToUrl(urlInputDraft) },
                    modifier = Modifier.height(54.dp).testTag("theater_go_url_btn")
                ) {
                    Text("Go")
                }
            }
            Spacer(Modifier.height(8.dp))
            // Open Current URL in Full-Screen Signed-In Chrome Tab OR True Full-Screen Built-In Theater
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = { openInSignedInChromeTab(currentUrl, "Current Site") },
                    modifier = Modifier.weight(1.35f).height(48.dp).testTag("theater_youtube_signin_btn")
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = "Open Signed In", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Signed-In (Chrome)", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        OverBoltDebugLogger.logUiPress("THEATER_CLEAR_COOKIES", "Clearing embedded WebView cookies")
                        CarTheaterWebViewConfigurator.clearAllTheaterCookies {
                            navigateToUrl("https://m.youtube.com")
                            viewModel.postStatus("Cleared embedded theater cookies.")
                        }
                    },
                    modifier = Modifier.weight(0.75f).height(48.dp).testTag("theater_youtube_signout_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "Clear WebView", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", maxLines = 1)
                }
            }
        }

        // 5. EMBEDDED WIDESCREEN VIDEO PLAYER (TALLER 300dp + SCROLL FIX + TRUE FULLSCREEN MODAL)
        item {
            val playerHeight = if (passengerRightSplitEnabled) 300.dp else 300.dp
            val rightFraction = (splitRatioDraft.coerceIn(35, 65)) / 100f
            val leftFraction = (1f - rightFraction).coerceAtLeast(0.35f)

            Surface(
                shape = MaterialTheme.shapes.large,
                color = CarbonObsidian,
                border = BorderStroke(
                    1.5.dp,
                    if (passengerRightSplitEnabled) RegenEmerald.copy(alpha = 0.7f) else HairlineSlateBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(playerHeight)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // LEFT PANE (Driver Side): Live Google Maps when Right-Side Video Split is enabled
                    if (passengerRightSplitEnabled) {
                        Box(
                            modifier = Modifier
                                .weight(leftFraction)
                                .fillMaxHeight()
                                .testTag("theater_left_maps_pane")
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        webViewClient = WebViewClient()
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onGeolocationPermissionsShowPrompt(
                                                origin: String?,
                                                callback: GeolocationPermissions.Callback?
                                            ) {
                                                callback?.invoke(origin, true, false)
                                            }
                                        }
                                        CarTheaterWebViewConfigurator.configure(this, softwareFix)
                                        loadUrl("https://www.google.com/maps")
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )

                            // Compact Driver Telemetry Pill at top-left of Google Maps
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = CarbonObsidian.copy(alpha = 0.84f),
                                border = BorderStroke(1.dp, BoltElectricCyan.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "MAPS • ${telemetry.speedMph.toInt()} mph",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = BoltElectricCyan,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        // Subtle center seam separating Driver Maps from Kid's Right-Side Video
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(HairlineSlateBorder)
                        )
                    }

                    // RIGHT PANE (or Full Width when split is OFF): Video Player
                    Box(
                        modifier = Modifier
                            .weight(if (passengerRightSplitEnabled) rightFraction else 1f)
                            .fillMaxHeight()
                            .testTag("theater_right_video_pane")
                    ) {
                        if (localVideoUri != null) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        val controller = MediaController(ctx)
                                        controller.setAnchorView(this)
                                        setMediaController(controller)
                                        setVideoURI(localVideoUri)
                                        start()
                                    }
                                },
                                update = { vv ->
                                    if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) {
                                        vv.alpha = 0.02f
                                    } else {
                                        vv.alpha = 1f
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        webViewClient = object : WebViewClient() {
                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                super.onPageFinished(view, url)
                                                view?.evaluateJavascript(
                                                    CarTheaterJsBridge.buildApplyTuningScript(
                                                        audioDelayMs, audioGainPct, effectiveQualityMode, playbackRate
                                                    ),
                                                    null
                                                )
                                            }
                                        }
                                        webChromeClient = WebChromeClient()
                                        CarTheaterWebViewConfigurator.configure(this, softwareFix)
                                        // Allow smooth scrolling inside the embedded WebView without LazyColumn stealing touches
                                        setOnTouchListener { v, event ->
                                            if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                                                v.parent?.requestDisallowInterceptTouchEvent(true)
                                            }
                                            false
                                        }
                                        loadUrl(currentUrl)
                                        webViewRef = this
                                    }
                                },
                                update = { wv ->
                                    wv.setLayerType(
                                        if (softwareFix) android.view.View.LAYER_TYPE_SOFTWARE else android.view.View.LAYER_TYPE_HARDWARE,
                                        null
                                    )
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Subtle Passenger-Only Label when Split Mode is active
                        if (passengerRightSplitEnabled && effectiveQualityMode != TheaterQualityMode.AUDIO_ONLY) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = CarbonObsidian.copy(alpha = 0.78f),
                                border = BorderStroke(1.dp, RegenEmerald.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                            ) {
                                Text(
                                    text = "PASSENGER VIDEO",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RegenEmerald,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        // Subtle HUD Reveal Chip when Auto-Hiding Overlay is hidden
                        if (!showVideoHudOverlay && effectiveQualityMode != TheaterQualityMode.AUDIO_ONLY) {
                            FilledTonalIconButton(
                                onClick = {
                                    showVideoHudOverlay = true
                                    hudInteractionTick++
                                },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = CarbonObsidian.copy(alpha = 0.72f),
                                    contentColor = BoltElectricCyan
                                ),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(8.dp)
                                    .size(48.dp)
                                    .testTag("theater_reveal_hud_btn")
                            ) {
                                Icon(Icons.Default.Tune, contentDescription = "Show Video Controls")
                            }
                        }

                        // Auto-Hiding On-Screen Controls (Play/Pause, Like, Dislike, Watch Later — hides after 4s)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showVideoHudOverlay && effectiveQualityMode != TheaterQualityMode.AUDIO_ONLY,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(28.dp),
                                color = CarbonObsidian.copy(alpha = 0.86f),
                                border = BorderStroke(1.dp, BoltElectricCyan.copy(alpha = 0.55f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            hudInteractionTick++
                                            webViewRef?.evaluateJavascript(CarTheaterJsBridge.buildPlayPauseToggleScript(), null)
                                        },
                                        modifier = Modifier.size(48.dp).testTag("hud_play_pause_btn")
                                    ) {
                                        Icon(
                                            if (lagMetrics.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = "Play or Pause",
                                            tint = BoltElectricCyan
                                        )
                                    }
                                    IconButton(
                                        onClick = { triggerYouTubeOverlayAction("LIKE") },
                                        modifier = Modifier.size(48.dp).testTag("hud_like_btn")
                                    ) {
                                        Icon(Icons.Default.ThumbUp, contentDescription = "Like Video", tint = RegenEmerald)
                                    }
                                    IconButton(
                                        onClick = { triggerYouTubeOverlayAction("DISLIKE") },
                                        modifier = Modifier.size(48.dp).testTag("hud_dislike_btn")
                                    ) {
                                        Icon(Icons.Default.ThumbDown, contentDescription = "Dislike Video", tint = ThermalAmber)
                                    }
                                    IconButton(
                                        onClick = { triggerYouTubeOverlayAction("WATCH_LATER") },
                                        modifier = Modifier.size(48.dp).testTag("hud_watch_later_btn")
                                    ) {
                                        Icon(Icons.Default.WatchLater, contentDescription = "Add to Watch Later", tint = ArbitrageGold)
                                    }
                                    IconButton(
                                        onClick = { showVideoHudOverlay = false },
                                        modifier = Modifier.size(48.dp).testTag("hud_hide_btn")
                                    ) {
                                        Icon(Icons.Default.VisibilityOff, contentDescription = "Hide Overlay", tint = CockpitTextSecondary)
                                    }
                                }
                            }
                        }

                        // Audio-Only Cover Overlay (Covers ONLY the video pane so Google Maps stays clear!)
                        if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(CarbonObsidian.copy(alpha = 0.92f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Headphones,
                                        contentDescription = "Audio Only Mode",
                                        tint = RegenEmerald,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text("AUDIO-ONLY MODE", style = MaterialTheme.typography.titleSmall, color = RegenEmerald)
                                    Text(
                                        text = "Video masked (${audioGainPct}% gain audio active)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CockpitTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Large Touch-Friendly Car Transport Bar (48dp+ touch targets for Bolt touchscreen!)
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { webViewRef?.evaluateJavascript(CarTheaterJsBridge.buildSeekRelativeScript(-10), null) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("theater_rewind_10_btn"),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Icon(Icons.Default.Replay10, contentDescription = "Back 10s")
                }
                Button(
                    onClick = { webViewRef?.evaluateJavascript(CarTheaterJsBridge.buildPlayPauseToggleScript(), null) },
                    modifier = Modifier.weight(1.3f).height(48.dp).testTag("theater_play_pause_btn"),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play Pause")
                    Text("Play/Pause", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { webViewRef?.evaluateJavascript(CarTheaterJsBridge.buildSeekRelativeScript(10), null) },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("theater_forward_10_btn"),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Icon(Icons.Default.Forward10, contentDescription = "Forward 10s")
                }
                OutlinedButton(
                    onClick = { isFullscreenPlayer = !isFullscreenPlayer },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("theater_expand_btn"),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Icon(
                        if (isFullscreenPlayer) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = "Expand Video"
                    )
                }
            }
        }

        // 6. REAL-TIME LAG & AUDIO/VIDEO SYNC TUNER (THE USER'S EXACT REQUEST!)
        item {
            CockpitCard(borderColor = if (lagMetrics.dropPercent > 8.0) ThermalAmber else HairlineSlateBorder) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Tune, contentDescription = "Lag and Sync Tuner", tint = BoltElectricCyan)
                        Text("Lag Buster & Sync", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                    // 1-Tap Auto-Fix Lag button downgrades video quality or switches to Audio-Only when frames drop
                    FilledTonalButton(
                        onClick = {
                            val nextMode = when (qualityMode) {
                                TheaterQualityMode.AUTO -> TheaterQualityMode.LOW_LAG_480P
                                TheaterQualityMode.SMOOTH_720P -> TheaterQualityMode.LOW_LAG_480P
                                TheaterQualityMode.LOW_LAG_480P -> TheaterQualityMode.ULTRA_LOW_360P
                                TheaterQualityMode.ULTRA_LOW_360P -> TheaterQualityMode.AUDIO_ONLY
                                TheaterQualityMode.AUDIO_ONLY -> TheaterQualityMode.LOW_LAG_480P
                            }
                            val recommendedDelay = if (audioDelayMs == 0) 180 else audioDelayMs
                            persistTuning(newDelay = recommendedDelay, newQuality = nextMode)
                            OverBoltDebugLogger.logUiPress("THEATER_AUTOFIX_LAG", "mode=${nextMode.label} delay=${recommendedDelay}ms")
                            viewModel.postStatus("Lag Auto-Fix applied: ${nextMode.label} + ${recommendedDelay}ms A/V sync offset.")
                        },
                        modifier = Modifier.testTag("theater_autofix_lag_btn"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.AutoFixHigh, contentDescription = "Auto Fix Lag", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Auto-Fix", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }

                // Live Dropped-Frame & Buffer Telemetry Tiles
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryStatTile(
                        label = "Frame Drops",
                        value = String.format(Locale.US, "%.1f%%", lagMetrics.dropPercent),
                        accentColor = if (lagMetrics.dropPercent > 8.0) FaultCrimson else RegenEmerald,
                        subtext = "${lagMetrics.droppedFrames}/${lagMetrics.totalFrames} frames",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryStatTile(
                        label = "Buffer / Res",
                        value = String.format(Locale.US, "%.1fs", lagMetrics.bufferedAheadSec),
                        accentColor = BoltElectricCyan,
                        subtext = if (lagMetrics.videoHeight > 0) "${lagMetrics.videoWidth}x${lagMetrics.videoHeight}" else "Waiting video",
                        modifier = Modifier.weight(1f)
                    )
                }

                HorizontalDivider(color = HairlineSlateBorder)

                // A. VIDEO QUALITY / LAG-REDUCTION PROFILE SELECTOR
                Text("Video Quality & Lag-Reduction Mode:", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TheaterQualityMode.entries.forEach { mode ->
                        FilterChip(
                            selected = qualityMode == mode,
                            onClick = { persistTuning(newQuality = mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("theater_quality_${mode.key.lowercase()}")
                        )
                    }
                }
                Text(qualityMode.description, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)

                HorizontalDivider(color = HairlineSlateBorder)

                // B. AUDIO/VIDEO LIP-SYNC OFFSET SLIDER (-1000 ms to +1000 ms)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Audio/Video Lip-Sync Offset", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = String.format(Locale.US, "%+d ms", audioDelayMs),
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = if (audioDelayMs == 0) CockpitTextSecondary else BoltElectricCyan
                    )
                }
                Slider(
                    value = audioDelayMs.toFloat(),
                    onValueChange = { raw ->
                        val snapped = (raw / 25f).roundToInt() * 25
                        audioDelayMs = snapped
                    },
                    onValueChangeFinished = { persistTuning(newDelay = audioDelayMs) },
                    valueRange = -1000f..1000f,
                    modifier = Modifier.fillMaxWidth().testTag("theater_av_sync_slider")
                )
                Text(
                    text = "Slide RIGHT (+ms) to delay sound when wireless car video lags behind Bolt Bluetooth speakers. Slide LEFT (-ms) when Bluetooth audio trails video.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextDim
                )

                // 1-Tap Wireless Sync Presets
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "0ms Wired", 180 to "+180ms AA", 320 to "+320ms BT", -200 to "-200ms").forEach { (ms, label) ->
                        OutlinedButton(
                            onClick = { persistTuning(newDelay = ms) },
                            modifier = Modifier.weight(1f).testTag("sync_preset_$ms"),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                }

                HorizontalDivider(color = HairlineSlateBorder)

                // C. WEB AUDIO VOLUME BOOST (100%..150%) & PLAYBACK SPEED
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Car Speaker Audio Boost (Gain)", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = "$audioGainPct%",
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = RegenEmerald
                    )
                }
                Slider(
                    value = audioGainPct.coerceIn(100, 150).toFloat(),
                    onValueChange = { audioGainPct = ((it / 10f).roundToInt() * 10).coerceIn(100, 150) },
                    onValueChangeFinished = { persistTuning(newGain = audioGainPct.coerceIn(100, 150)) },
                    valueRange = 100f..150f,
                    modifier = Modifier.fillMaxWidth().testTag("theater_audio_gain_slider")
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                        FilterChip(
                            selected = playbackRate == spd,
                            onClick = { playbackRate = spd },
                            label = { Text("${spd}x", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // D. SOFTWARE PROJECTION LAYER FIX
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Software Render Fallback", style = MaterialTheme.typography.titleSmall)
                        Text("Fixes black video screen over some wireless dongles (higher CPU)", style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
                    }
                    Switch(
                        checked = softwareFix,
                        onCheckedChange = { persistTuning(newSwFix = it) },
                        modifier = Modifier.testTag("theater_sw_render_switch")
                    )
                }
            }
        }
    }

    // TRUE FULL-SCREEN MODAL FOR EMBEDDED THEATER (100% OF SCREEN HEIGHT, ZERO CRAMPING!)
    if (isFullscreenPlayer) {
        Dialog(
            onDismissRequest = { isFullscreenPlayer = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(CarbonObsidian)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .testTag("theater_true_fullscreen_dialog")
            ) {
                if (localVideoUri != null) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoURI(localVideoUri)
                                start()
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        view?.evaluateJavascript(
                                            CarTheaterJsBridge.buildApplyTuningScript(
                                                audioDelayMs, audioGainPct, effectiveQualityMode, playbackRate
                                            ),
                                            null
                                        )
                                    }
                                }
                                webChromeClient = WebChromeClient()
                                CarTheaterWebViewConfigurator.configure(this, softwareFix)
                                loadUrl(currentUrl)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                FilledIconButton(
                    onClick = { isFullscreenPlayer = false },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = CarbonObsidian.copy(alpha = 0.85f),
                        contentColor = BoltElectricCyan
                    ),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .size(48.dp)
                        .testTag("theater_fullscreen_close_btn")
                ) {
                    Icon(Icons.Default.FullscreenExit, contentDescription = "Exit Full Screen")
                }
            }
        }
    }

    // EDGE-TO-EDGE FULL-DASH SPLIT-SCREEN MODAL (LEFT = GOOGLE MAPS | RIGHT = KID'S VIDEO)
    if (showFullDashSplitDialog) {
        FullDashSplitDialog(
            videoUrl = currentUrl,
            localVideoUri = localVideoUri,
            rightSplitPercent = splitRatioDraft,
            softwareFix = softwareFix,
            audioDelayMs = audioDelayMs,
            audioGainPct = audioGainPct,
            effectiveQualityMode = effectiveQualityMode,
            playbackRate = playbackRate,
            speedMph = telemetry.speedMph,
            socPercent = telemetry.displayedSocPercent,
            onDismiss = { showFullDashSplitDialog = false }
        )
    }
}

/**
 * Full-screen edge-to-edge split-screen dialog built for your 2021 Bolt EV's 10.2" landscape dash:
 *   - LEFT SIDE (Driver): Live Google Maps with compact speed & SoC HUD badge.
 *   - RIGHT SIDE (Passenger / Kid): Strictly right-aligned video player (YouTube/Web OR Local MP4)
 *     with compact Play/Pause & Exit controls.
 */
@Composable
private fun FullDashSplitDialog(
    videoUrl: String,
    localVideoUri: Uri?,
    rightSplitPercent: Int,
    softwareFix: Boolean,
    audioDelayMs: Int,
    audioGainPct: Int,
    effectiveQualityMode: TheaterQualityMode,
    playbackRate: Float,
    speedMph: Double,
    socPercent: Double,
    onDismiss: () -> Unit
) {
    val rightWeight = rightSplitPercent.coerceIn(35, 65) / 100f
    val leftWeight = (1f - rightWeight).coerceAtLeast(0.35f)
    var dialogVideoWebView by remember { mutableStateOf<WebView?>(null) }
    var dialogLocalVideoView by remember { mutableStateOf<VideoView?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(CarbonObsidian)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("full_dash_split_dialog")
        ) {
            // LEFT SIDE: Driver's Google Maps
            Box(
                modifier = Modifier
                    .weight(leftWeight)
                    .fillMaxHeight()
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            webViewClient = WebViewClient()
                            webChromeClient = object : WebChromeClient() {
                                override fun onGeolocationPermissionsShowPrompt(
                                    origin: String?,
                                    callback: GeolocationPermissions.Callback?
                                ) {
                                    callback?.invoke(origin, true, false)
                                }
                            }
                            CarTheaterWebViewConfigurator.configure(this, softwareFix)
                            loadUrl("https://www.google.com/maps")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = CarbonObsidian.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, BoltElectricCyan),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "${speedMph.toInt()} mph • ${socPercent.toInt()}% SoC",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = BoltElectricCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Center Divider
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(HairlineSlateBorder)
            )

            // RIGHT SIDE: Kid / Passenger Video Pane
            Box(
                modifier = Modifier
                    .weight(rightWeight)
                    .fillMaxHeight()
            ) {
                if (localVideoUri != null) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                val controller = MediaController(ctx)
                                controller.setAnchorView(this)
                                setMediaController(controller)
                                setVideoURI(localVideoUri)
                                start()
                                dialogLocalVideoView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        view?.evaluateJavascript(
                                            CarTheaterJsBridge.buildApplyTuningScript(
                                                audioDelayMs, audioGainPct, effectiveQualityMode, playbackRate
                                            ),
                                            null
                                        )
                                    }
                                }
                                webChromeClient = WebChromeClient()
                                CarTheaterWebViewConfigurator.configure(this, softwareFix)
                                loadUrl(videoUrl)
                                dialogVideoWebView = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (effectiveQualityMode == TheaterQualityMode.AUDIO_ONLY) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(CarbonObsidian.copy(alpha = 0.94f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Headphones, contentDescription = "Audio Only", tint = RegenEmerald, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(6.dp))
                            Text("AUDIO-ONLY ACTIVE", style = MaterialTheme.typography.titleMedium, color = RegenEmerald)
                        }
                    }
                }

                // Compact Floating Controls on Top-Right of Passenger Pane (48dp touch targets)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = {
                            if (localVideoUri != null) {
                                dialogLocalVideoView?.let { vv -> if (vv.isPlaying) vv.pause() else vv.start() }
                            } else {
                                dialogVideoWebView?.evaluateJavascript(CarTheaterJsBridge.buildPlayPauseToggleScript(), null)
                            }
                        },
                        modifier = Modifier.size(48.dp).testTag("full_dash_play_pause_btn")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play or Pause Video")
                    }
                    FilledIconButton(
                        onClick = onDismiss,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = CarbonObsidian.copy(alpha = 0.88f),
                            contentColor = FaultCrimson
                        ),
                        modifier = Modifier.size(48.dp).testTag("full_dash_exit_btn")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Exit Full-Dash Split")
                    }
                }
            }
        }
    }
}
