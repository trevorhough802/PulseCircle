package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.data.remote.ActivityStatus
import com.google.android.gms.location.Granularity
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class DeviceTelemetry(
    val latitude: Double,
    val longitude: Double,
    val speedMps: Double,
    val accuracyMeters: Double,
    val activityStatus: ActivityStatus,
    val batteryLevel: Int,
    val isCharging: Boolean,
    val timestampMillis: Long,
    val providerSource: String = "Fused",
    val bearingDegrees: Float = 0f
)

class LocationAndTelemetryManager(private val context: Context) {
    private val fusedClient = LocationServices.getFusedLocationProviderClient(context)
    private val systemLocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasFineLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun readBatteryStatus(): Pair<Int, Boolean> {
        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return pct to charging
    }

    @SuppressLint("MissingPermission")
    fun observeLiveTelemetry(highFrequency: Boolean): Flow<DeviceTelemetry> = callbackFlow {
        if (!hasLocationPermission()) {
            close()
            return@callbackFlow
        }

        // Turbo Real-Time mode disables GMS batching (MaxUpdateDelayMillis = 0) and removes distance gating
        val intervalMs = if (highFrequency) 1000L else 5000L
        val minIntervalMs = if (highFrequency) 500L else 2500L
        val minDistanceM = if (highFrequency) 0f else 5.0f

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
            .setMinUpdateIntervalMillis(minIntervalMs)
            .setMinUpdateDistanceMeters(minDistanceM)
            .setMaxUpdateDelayMillis(0L)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(false)
            .build()

        val stateLock = Any()
        var previousLocation: Location? = null
        var lastEmitWallMs = 0L

        fun emitLocation(location: Location, sourceLabel: String) {
            val now = System.currentTimeMillis()
            val computedSpeedMps: Double
            synchronized(stateLock) {
                val prev = previousLocation
                if (prev != null && !shouldAcceptFix(
                        candidate = location,
                        previous = prev,
                        nowMs = now,
                        lastEmitWallMs = lastEmitWallMs,
                        highFrequency = highFrequency
                    )
                ) {
                    return
                }

                computedSpeedMps = if (location.hasSpeed() && location.speed >= 0f) {
                    location.speed.toDouble()
                } else if (prev != null) {
                    val dtMs = (location.time - prev.time).coerceAtLeast(350L)
                    val dtSec = dtMs / 1000.0
                    val dist = haversineMeters(
                        prev.latitude,
                        prev.longitude,
                        location.latitude,
                        location.longitude
                    )
                    // Ignore sub-meter GPS drift when stationary
                    if (dist < 1.2 && dtSec < 2.0) 0.0 else (dist / dtSec).coerceIn(0.0, 120.0)
                } else {
                    0.0
                }
                previousLocation = location
                lastEmitWallMs = now
            }

            val (battery, charging) = readBatteryStatus()
            val activity = ActivityStatus.fromSpeedMps(computedSpeedMps)
            trySend(
                DeviceTelemetry(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    speedMps = computedSpeedMps,
                    accuracyMeters = location.accuracy.toDouble().coerceIn(0.0, 5000.0),
                    activityStatus = activity,
                    batteryLevel = battery,
                    isCharging = charging,
                    timestampMillis = now,
                    providerSource = sourceLabel,
                    bearingDegrees = if (location.hasBearing()) location.bearing else 0f
                )
            )
        }

        fusedClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) emitLocation(loc, "Cached")
        }

        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { emitLocation(it, "Fused") }
            }
        }
        fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())

        // Parallel raw GPS hardware stream in Turbo mode so direct GPS / NMEA / mock fixes bypass GMS coalescing lag
        var rawGpsListener: LocationListener? = null
        if (highFrequency && hasFineLocationPermission() && systemLocationManager != null) {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    emitLocation(location, "GPS")
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            val gpsEnabled = runCatching {
                systemLocationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
            }.getOrDefault(false)
            if (gpsEnabled) {
                runCatching {
                    systemLocationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        500L,
                        0f,
                        listener,
                        Looper.getMainLooper()
                    )
                    rawGpsListener = listener
                }
            }
        }

        awaitClose {
            fusedClient.removeLocationUpdates(fusedCallback)
            rawGpsListener?.let { listener ->
                runCatching { systemLocationManager?.removeUpdates(listener) }
            }
        }
    }

    companion object {
        fun shouldAcceptFix(
            candidate: Location,
            previous: Location,
            nowMs: Long,
            lastEmitWallMs: Long,
            highFrequency: Boolean
        ): Boolean {
            // Reject stale fixes older than 2s before the previous fix
            if (candidate.time + 2000L < previous.time) return false
            val wallDelta = nowMs - lastEmitWallMs
            val movedMeters = haversineMeters(
                previous.latitude,
                previous.longitude,
                candidate.latitude,
                candidate.longitude
            )
            val minGapMs = if (highFrequency) 350L else 2000L
            // Suppress back-to-back dual-provider echoes unless position actually shifted significantly
            if (wallDelta < minGapMs && movedMeters < 1.5) return false
            return true
        }

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }
    }
}
