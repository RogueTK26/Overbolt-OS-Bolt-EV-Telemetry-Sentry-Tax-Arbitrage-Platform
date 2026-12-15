package com.example.overbolt.theater

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * =========================================================================================
 * OVERBOLT OS — ANDROID AUTO 10.2" DASH VIDEO BUS & MEDIAPROJECTION MIRRORING SERVICE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF HOW YOUTUBE SHOWS ON YOUR 2021 BOLT EV 10.2" DASH:
 * Android Auto gives `OverBoltCarAppService` a real hardware `android.view.Surface` (881x451 px
 * on your 2021 Bolt EV via AAWireless TWO+) when you open "Dash Video Theater (Parked)" on the
 * car screen.
 *
 * `OverBoltDashVideoBus` supports TWO seamless modes on that Bolt EV surface:
 *   1. LIVE PHONE / YOUTUBE APP MIRROR (`MediaProjection`):
 *      Tap "Cast YouTube to Bolt Dash" on your OnePlus 13 -> approve Android's standard screen-cast
 *      prompt -> open the native signed-in YouTube app on your phone -> whatever plays on your phone
 *      mirrors straight onto the Bolt EV 10.2" screen while audio plays cleanly over Bolt Bluetooth!
 *   2. ZERO-PERMISSION EMBEDDED DASH THEATER (`VirtualDisplay` + `Presentation`):
 *      Even without granting screen capture, tapping "Dash Video Theater (Parked)" on the Bolt dash
 *      immediately creates a VirtualDisplay WebView directly on the car's `Surface` loaded with
 *      YouTube / Plex / Twitch / Tubi, with direct car-touchscreen click & scroll forwarding!
 *
 * STRICT SAFETY: On Android 14–17 (API 34–37), `MediaProjection` MUST run inside a dedicated
 * `foregroundServiceType="mediaProjection"` service AND register a `MediaProjection.Callback`
 * BEFORE calling `createVirtualDisplay(...)`. This service enforces both rules cleanly.
 */
object OverBoltDashVideoBus {

    private val _isPhoneMirrorArmed = MutableStateFlow(false)
    val isPhoneMirrorArmed: StateFlow<Boolean> = _isPhoneMirrorArmed.asStateFlow()

    private val _isDashSurfaceAttached = MutableStateFlow(false)
    val isDashSurfaceAttached: StateFlow<Boolean> = _isDashSurfaceAttached.asStateFlow()

    private val _activeDashUrl = MutableStateFlow("https://m.youtube.com")
    val activeDashUrl: StateFlow<String> = _activeDashUrl.asStateFlow()

    private val _statusLine = MutableStateFlow("Idle — Tap 'Dash Video Theater' on your Bolt EV screen")
    val statusLine: StateFlow<String> = _statusLine.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeProjection: MediaProjection? = null

    @Volatile
    private var mirrorVirtualDisplay: VirtualDisplay? = null

    @Volatile
    private var pendingSurface: Surface? = null
    private var pendingWidth: Int = 881
    private var pendingHeight: Int = 451
    private var pendingDpi: Int = 160

    fun setActiveUrl(url: String) {
        val clean = url.trim().ifBlank { "https://m.youtube.com" }
        _activeDashUrl.value = clean
    }

    internal fun onProjectionStarted(projection: MediaProjection) {
        activeProjection = projection
        _isPhoneMirrorArmed.value = true
        _statusLine.value = "Phone / YouTube Mirror ARMED — Tap 'Dash Video Theater' on Bolt dash!"
        OverBoltDebugLogger.logTheater("MIRROR_ARMED", "MediaProjection live and ready for Bolt EV Surface")
        // If the Bolt EV dash surface is ALREADY open, bind the mirror immediately!
        val surface = pendingSurface
        if (surface != null && surface.isValid) {
            attachMirrorToSurface(surface, pendingWidth, pendingHeight, pendingDpi)
        }
    }

    internal fun onProjectionStopped() {
        releaseMirrorDisplayOnly()
        activeProjection = null
        _isPhoneMirrorArmed.value = false
        _statusLine.value = "Phone screen mirroring stopped."
        OverBoltDebugLogger.logTheater("MIRROR_STOPPED", "MediaProjection stopped cleanly")
    }

    /**
     * Binds the live phone screen (e.g. signed-in YouTube app) onto the Bolt EV's Android Auto Surface.
     * Returns true if MediaProjection mirroring attached, or false if the dash should use embedded WebView mode.
     */
    fun attachMirrorToSurface(surface: Surface, width: Int, height: Int, dpi: Int): Boolean {
        pendingSurface = surface
        pendingWidth = width.coerceAtLeast(320)
        pendingHeight = height.coerceAtLeast(240)
        pendingDpi = dpi.coerceIn(120, 320)
        _isDashSurfaceAttached.value = true

        val proj = activeProjection ?: return false
        return runCatching {
            releaseMirrorDisplayOnly()
            mirrorVirtualDisplay = proj.createVirtualDisplay(
                "OverBoltDashMirror",
                pendingWidth,
                pendingHeight,
                pendingDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                surface,
                null,
                mainHandler
            )
            _statusLine.value = "LIVE MIRRORING TO BOLT 10.2\" DASH (${pendingWidth}x${pendingHeight})"
            OverBoltDebugLogger.logTheater(
                "MIRROR_ATTACHED",
                "Attached MediaProjection VirtualDisplay (${pendingWidth}x${pendingHeight} @ ${pendingDpi}dpi) to Bolt Surface"
            )
            true
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("MIRROR_ATTACH_FAIL", "createVirtualDisplay failed: ${err.message}")
            _statusLine.value = "Mirror attach error: ${err.message}"
        }.getOrDefault(false)
    }

    fun detachDashSurface() {
        pendingSurface = null
        _isDashSurfaceAttached.value = false
        releaseMirrorDisplayOnly()
        if (_isPhoneMirrorArmed.value) {
            _statusLine.value = "Mirror armed (waiting for Bolt Dash Video Theater screen)"
        }
    }

    private fun releaseMirrorDisplayOnly() {
        runCatching { mirrorVirtualDisplay?.release() }
        mirrorVirtualDisplay = null
    }
}

/**
 * Dedicated Android 14–17 compliant `foregroundServiceType="mediaProjection"` service.
 * Holds the user-approved `MediaProjection` token so mirroring continues smoothly while you switch
 * from OverBolt to the signed-in native YouTube app on your OnePlus 13!
 */
class DashProjectionService : Service() {

    private var mediaProjection: MediaProjection? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            OverBoltDebugLogger.logTheater("MIRROR_CB_STOP", "System revoked MediaProjection session")
            OverBoltDashVideoBus.onProjectionStopped()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProjectionAndService()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            OverBoltDebugLogger.logTheater("MIRROR_SVC_BAD_INTENT", "Missing MediaProjection grant intent")
            stopSelf()
            return START_NOT_STICKY
        }

        // CRITICAL ANDROID 14-17 ORDER: Start foreground with FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        // BEFORE calling mediaProjectionManager.getMediaProjection(...)!
        ensureChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        runCatching {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mgr.getMediaProjection(resultCode, resultData)
            if (proj == null) {
                OverBoltDebugLogger.logTheater("MIRROR_SVC_NULL", "getMediaProjection returned null")
                stopSelf()
                return START_NOT_STICKY
            }
            // Mandatory on Android 14+ BEFORE createVirtualDisplay()
            proj.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))
            mediaProjection = proj
            OverBoltDashVideoBus.onProjectionStarted(proj)
        }.onFailure { err ->
            OverBoltDebugLogger.logTheater("MIRROR_SVC_ERR", "Failed to start MediaProjection: ${err.message}")
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun stopProjectionAndService() {
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        OverBoltDashVideoBus.onProjectionStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { mediaProjection?.unregisterCallback(projectionCallback) }
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        OverBoltDashVideoBus.onProjectionStopped()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "Bolt Dash Video Mirror",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Streams phone video (e.g. YouTube) to your 2021 Bolt EV Android Auto screen while parked."
                }
                mgr.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OverBolt Dash Video Theater")
            .setContentText("Ready to mirror YouTube to your 2021 Bolt EV 10.2\" screen (Parked)")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "overbolt_dash_mirror"
        private const val NOTIF_ID = 2025
        private const val ACTION_START = "com.example.overbolt.action.START_DASH_MIRROR"
        private const val ACTION_STOP = "com.example.overbolt.action.STOP_DASH_MIRROR"
        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"

        fun startMirroring(context: Context, resultCode: Int, resultData: Intent) {
            val intent = Intent(context, DashProjectionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, resultData)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopMirroring(context: Context) {
            val intent = Intent(context, DashProjectionService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
