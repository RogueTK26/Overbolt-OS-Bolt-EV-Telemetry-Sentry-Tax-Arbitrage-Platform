package com.example.overbolt.obd

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * =========================================================================================
 * OVERBOLT OS — ACTIVE BACKGROUND STATUS SERVICE (CAR + WATCH)
 * =========================================================================================
 *
 * Keeps OverBolt OS alive in the background whenever it is connected to your car or
 * listening for your Amazfit Balance 2 watch, using a clean, plain-English notification
 * ("OverBolt OS is Active") whose subtitle accurately reflects what is currently running.
 */
class BoltTelemetryForegroundService : Service() {

    companion object {
        const val CHANNEL_ID = "overbolt_active_status_channel"
        const val NOTIFICATION_ID = 2021
        private const val EXTRA_STATUS = "status"
        private const val EXTRA_CAR_ACTIVE = "car_active"
        private const val EXTRA_LOCATION_WATCH = "location_watch"

        fun computeSafeForegroundServiceType(
            context: Context,
            carActive: Boolean,
            locationWatchActive: Boolean
        ): Int {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
            var fgType = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC

            val hasBtPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
            if (carActive && hasBtPermission) {
                fgType = fgType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }

            val hasLocationPermission =
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    PackageManager.PERMISSION_GRANTED
            if (locationWatchActive && hasLocationPermission) {
                fgType = fgType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            return fgType
        }

        fun startOrUpdate(
            context: Context,
            statusText: String = "Ready for your watch",
            carActive: Boolean = false,
            locationWatchActive: Boolean = false
        ) {
            val intent = Intent(context, BoltTelemetryForegroundService::class.java).apply {
                putExtra(EXTRA_STATUS, statusText)
                putExtra(EXTRA_CAR_ACTIVE, carActive)
                putExtra(EXTRA_LOCATION_WATCH, locationWatchActive)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun start(context: Context, statusText: String = "Connected to your car") {
            startOrUpdate(context, statusText, carActive = true, locationWatchActive = true)
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, BoltTelemetryForegroundService::class.java))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val statusText = intent?.getStringExtra(EXTRA_STATUS) ?: "Low-power standby • Ready for car & watch"
        val carActive = intent?.getBooleanExtra(EXTRA_CAR_ACTIVE, false) ?: false
        val locationWatchActive = intent?.getBooleanExtra(EXTRA_LOCATION_WATCH, false) ?: false
        ensureChannel()
        val notification = buildNotification(statusText)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgType = computeSafeForegroundServiceType(
                context = this,
                carActive = carActive,
                locationWatchActive = locationWatchActive
            )
            startForeground(NOTIFICATION_ID, notification, fgType)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "OverBolt OS Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when OverBolt OS is active for your car or watch."
                setShowBadge(false)
            }
            mgr.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(subtitle: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("OverBolt OS is Active")
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
