package com.example.location

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.local.PreferencesManager
import com.example.data.local.PulseDatabase
import com.example.data.remote.ActivityLogPayload
import com.example.data.remote.ActivityStatus
import com.example.data.remote.Circle
import com.example.data.remote.CircleRepository
import com.example.data.remote.LogEventType
import com.example.data.remote.ZonePayload
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Coordinates real-time dual-engine GPS capture, non-blocking conflated Firestore publishing,
 * and Foreground Service continuity without duplicate location listeners.
 */
class LiveTelemetryCoordinator private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = PreferencesManager(appContext)
    private val dao = PulseDatabase.getInstance(appContext).pulseDao()
    private val repository = CircleRepository(
        db = com.google.firebase.firestore.FirebaseFirestore.getInstance(
            appContext.getString(com.example.R.string.firestore_database_id)
        ),
        dao = dao,
        prefs = prefs
    )
    val locationManager = LocationAndTelemetryManager(appContext)

    private val _latestTelemetry = MutableStateFlow<DeviceTelemetry?>(null)
    val latestTelemetry: StateFlow<DeviceTelemetry?> = _latestTelemetry.asStateFlow()

    private val _isServiceActive = MutableStateFlow(false)
    val isServiceActive: StateFlow<Boolean> = _isServiceActive.asStateFlow()

    private val _lastCloudSyncLatencyMs = MutableStateFlow<Long?>(null)
    val lastCloudSyncLatencyMs: StateFlow<Long?> = _lastCloudSyncLatencyMs.asStateFlow()

    private val _syncCount = MutableStateFlow(0L)
    val syncCount: StateFlow<Long> = _syncCount.asStateFlow()

    private val _sharingPaused = MutableStateFlow(false)
    val sharingPaused: StateFlow<Boolean> = _sharingPaused.asStateFlow()

    private val activeCircleState = MutableStateFlow<Circle?>(null)
    private val zonesState = MutableStateFlow<List<ZonePayload>>(emptyList())
    private val isOnlineState = MutableStateFlow(true)
    private val currentUserNameState = MutableStateFlow("Me")

    private val publishChannel = Channel<DeviceTelemetry>(Channel.CONFLATED)
    private var inProcessLocationJob: Job? = null
    private var lastActivityLogTimeMs: Long = 0L
    private var lastActivityLoggedStatus: ActivityStatus? = null
    private var currentHighFrequency: Boolean = true

    init {
        startConflatedPublisher()
    }

    private fun startConflatedPublisher() {
        scope.launch {
            for (telemetry in publishChannel) {
                val user = Firebase.auth.currentUser ?: continue
                val circle = activeCircleState.value ?: continue
                val paused = _sharingPaused.value
                val online = isOnlineState.value
                val displayName = currentUserNameState.value.ifBlank {
                    user.displayName?.takeIf { it.isNotBlank() } ?: "Me"
                }

                val insideZone = zonesState.value.firstOrNull { zone ->
                    LocationAndTelemetryManager.haversineMeters(
                        telemetry.latitude,
                        telemetry.longitude,
                        zone.latitude,
                        zone.longitude
                    ) <= zone.radiusMeters
                }
                val placeLabel = insideZone?.name ?: when (telemetry.activityStatus) {
                    ActivityStatus.DRIVING -> "On the road • ${(telemetry.speedMps * 3.6).roundToInt()} km/h"
                    ActivityStatus.WALKING -> "Walking"
                    ActivityStatus.STILL -> "Stationary"
                }

                val t0 = SystemClock.elapsedRealtime()
                val res = repository.publishMemberTelemetry(
                    circle = circle,
                    displayName = displayName,
                    latitude = telemetry.latitude,
                    longitude = telemetry.longitude,
                    speedMps = telemetry.speedMps,
                    accuracyMeters = telemetry.accuracyMeters,
                    activityStatus = telemetry.activityStatus,
                    batteryLevel = telemetry.batteryLevel,
                    charging = telemetry.isCharging,
                    sharingPaused = paused,
                    placeLabel = placeLabel,
                    isOnline = online
                )
                if (res.isSuccess && online) {
                    _lastCloudSyncLatencyMs.value = (SystemClock.elapsedRealtime() - t0).coerceAtLeast(1L)
                    _syncCount.value = _syncCount.value + 1L
                }

                val now = System.currentTimeMillis()
                val statusChanged = lastActivityLoggedStatus != null &&
                    lastActivityLoggedStatus != telemetry.activityStatus
                if ((now - lastActivityLogTimeMs >= 20_000L || statusChanged) && !paused) {
                    lastActivityLogTimeMs = now
                    lastActivityLoggedStatus = telemetry.activityStatus
                    repository.recordActivityLog(
                        circle = circle,
                        memberName = displayName,
                        eventType = LogEventType.LOCATION_PING,
                        activityStatus = telemetry.activityStatus,
                        payload = ActivityLogPayload(
                            latitude = telemetry.latitude,
                            longitude = telemetry.longitude,
                            speedKmh = telemetry.speedMps * 3.6,
                            batteryLevel = telemetry.batteryLevel,
                            summary = "${telemetry.activityStatus.label} • ${(telemetry.speedMps * 3.6).roundToInt()} km/h • ${telemetry.batteryLevel}% battery",
                            zoneName = insideZone?.name ?: ""
                        ),
                        isOnline = online
                    )
                }
            }
        }
    }

    fun updateSessionContext(
        circle: Circle?,
        zones: List<ZonePayload>,
        isOnline: Boolean,
        userName: String
    ) {
        activeCircleState.value = circle
        zonesState.value = zones
        isOnlineState.value = isOnline
        currentUserNameState.value = userName
    }

    fun setSharingPaused(paused: Boolean) {
        _sharingPaused.value = paused
        _latestTelemetry.value?.let { publishChannel.trySend(it) }
    }

    fun onTelemetryReceived(telemetry: DeviceTelemetry) {
        _latestTelemetry.value = telemetry
        publishChannel.trySend(telemetry)
    }

    fun markServiceState(active: Boolean) {
        _isServiceActive.value = active
    }

    fun syncTrackingMode(highFrequency: Boolean, backgroundServiceEnabled: Boolean) {
        currentHighFrequency = highFrequency
        if (!locationManager.hasLocationPermission() || Firebase.auth.currentUser == null) {
            stopAllTracking()
            return
        }

        if (backgroundServiceEnabled) {
            inProcessLocationJob?.cancel()
            inProcessLocationJob = null
            val intent = Intent(appContext, LiveLocationService::class.java).apply {
                action = LiveLocationService.ACTION_START_OR_UPDATE
                putExtra(LiveLocationService.EXTRA_HIGH_FREQUENCY, highFrequency)
            }
            try {
                ContextCompat.startForegroundService(appContext, intent)
            } catch (e: Exception) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w("LiveTelemetry", "FGS start deferred (app backgrounded); using in-process GPS.")
                } else {
                    Log.w("LiveTelemetry", "Unable to start FGS: ${e.message}")
                }
                startInProcessFallback(highFrequency)
            }
        } else {
            stopForegroundServiceOnly()
            startInProcessFallback(highFrequency)
        }
    }

    private fun startInProcessFallback(highFrequency: Boolean) {
        if (inProcessLocationJob?.isActive == true && currentHighFrequency == highFrequency) return
        inProcessLocationJob?.cancel()
        inProcessLocationJob = scope.launch {
            locationManager.observeLiveTelemetry(highFrequency = highFrequency).collect { telemetry ->
                onTelemetryReceived(telemetry)
            }
        }
    }

    private fun stopForegroundServiceOnly() {
        val stopIntent = Intent(appContext, LiveLocationService::class.java).apply {
            action = LiveLocationService.ACTION_STOP
        }
        runCatching { appContext.startService(stopIntent) }
        _isServiceActive.value = false
    }

    fun stopAllTracking() {
        inProcessLocationJob?.cancel()
        inProcessLocationJob = null
        val stopIntent = Intent(appContext, LiveLocationService::class.java)
        runCatching { appContext.stopService(stopIntent) }
        _isServiceActive.value = false
    }

    companion object {
        @Volatile
        private var INSTANCE: LiveTelemetryCoordinator? = null

        fun getInstance(context: Context): LiveTelemetryCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: LiveTelemetryCoordinator(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
