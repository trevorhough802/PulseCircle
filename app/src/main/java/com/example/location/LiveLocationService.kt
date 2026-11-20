package com.example.location

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.example.notifications.AlertNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Foreground location service (`foregroundServiceType="location"`) keeping high-rate GPS capture
 * and encrypted Circle cloud sync alive even when the screen locks or the app is minimized.
 */
class LiveLocationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var locationJob: Job? = null
    private var activeHighFrequency: Boolean? = null
    private var lastNotificationUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTrackingAndSelf()
            return START_NOT_STICKY
        }

        val coordinator = LiveTelemetryCoordinator.getInstance(applicationContext)
        if (!coordinator.locationManager.hasLocationPermission()) {
            stopTrackingAndSelf()
            return START_NOT_STICKY
        }

        val highFrequency = intent?.getBooleanExtra(EXTRA_HIGH_FREQUENCY, true) ?: true

        if (!promoteToForeground(highFrequency)) {
            stopSelf()
            return START_NOT_STICKY
        }

        coordinator.markServiceState(true)
        if (locationJob?.isActive != true || activeHighFrequency != highFrequency) {
            activeHighFrequency = highFrequency
            locationJob?.cancel()
            locationJob = serviceScope.launch {
                coordinator.locationManager.observeLiveTelemetry(highFrequency = highFrequency)
                    .collect { telemetry ->
                        coordinator.onTelemetryReceived(telemetry)
                        maybeRefreshNotification(telemetry, highFrequency)
                    }
            }
        }

        return START_STICKY
    }

    private fun promoteToForeground(highFrequency: Boolean): Boolean {
        val statusText = if (highFrequency) {
            "Turbo Real-Time (0.5–1s) • Sharing encrypted live position"
        } else {
            "Balanced GPS • Sharing encrypted live position"
        }
        val notification = AlertNotificationManager.buildLiveTrackingNotification(this, statusText)
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                Log.w("LiveLocationService", "Foreground promotion blocked: ${e.message}")
            } else {
                Log.e("LiveLocationService", "Foreground promotion error: ${e.message}")
            }
            false
        }
    }

    private fun maybeRefreshNotification(telemetry: DeviceTelemetry, highFrequency: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastNotificationUpdateMs < 5000L) return
        lastNotificationUpdateMs = now
        val speedKmh = (telemetry.speedMps * 3.6).roundToInt()
        val mode = if (highFrequency) "Turbo Live" else "Balanced"
        val body = "$mode • ${telemetry.activityStatus.label} ($speedKmh km/h) • ±${telemetry.accuracyMeters.roundToInt()}m • ${telemetry.batteryLevel}%"
        val notification = AlertNotificationManager.buildLiveTrackingNotification(this, body)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        runCatching { manager?.notify(NOTIFICATION_ID, notification) }
    }

    private fun stopTrackingAndSelf() {
        locationJob?.cancel()
        locationJob = null
        LiveTelemetryCoordinator.getInstance(applicationContext).markServiceState(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        locationJob?.cancel()
        serviceScope.cancel()
        LiveTelemetryCoordinator.getInstance(applicationContext).markServiceState(false)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_OR_UPDATE = "com.example.location.ACTION_START_OR_UPDATE"
        const val ACTION_STOP = "com.example.location.ACTION_STOP"
        const val EXTRA_HIGH_FREQUENCY = "extra_high_frequency"
        private const val NOTIFICATION_ID = 4102
    }
}
