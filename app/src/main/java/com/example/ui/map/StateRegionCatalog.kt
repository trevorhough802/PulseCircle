package com.example.ui.map

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

@Serializable
data class StateRegion(
    val code: String,
    val name: String,
    val southLat: Double,
    val westLon: Double,
    val northLat: Double,
    val eastLon: Double
) {
    val centerLat: Double get() = (southLat + northLat) / 2.0
    val centerLon: Double get() = (westLon + eastLon) / 2.0
    val approxAreaDegSq: Double get() = (northLat - southLat) * (eastLon - westLon)

    fun contains(lat: Double, lon: Double): Boolean {
        return lat in southLat..northLat && lon in westLon..eastLon
    }
}

@Serializable
data class DownloadedStateMap(
    val code: String,
    val name: String,
    val southLat: Double,
    val westLon: Double,
    val northLat: Double,
    val eastLon: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Int,
    val sizeBytes: Long,
    val downloadedAtMillis: Long
) {
    fun toStateRegion(): StateRegion = StateRegion(
        code = code,
        name = name,
        southLat = southLat,
        westLon = westLon,
        northLat = northLat,
        eastLon = eastLon
    )
}

object StateRegionCatalog {

    val usStates: List<StateRegion> = listOf(
        StateRegion("AL", "Alabama", 30.14, -88.47, 35.01, -84.89),
        StateRegion("AK", "Alaska", 51.21, -179.15, 71.39, -129.98),
        StateRegion("AZ", "Arizona", 31.33, -114.82, 37.00, -109.04),
        StateRegion("AR", "Arkansas", 33.00, -94.62, 36.50, -89.64),
        StateRegion("CA", "California", 32.53, -124.48, 42.01, -114.13),
        StateRegion("CO", "Colorado", 36.99, -109.06, 41.00, -102.04),
        StateRegion("CT", "Connecticut", 40.95, -73.73, 42.05, -71.79),
        StateRegion("DE", "Delaware", 38.45, -75.79, 39.84, -74.98),
        StateRegion("DC", "District of Columbia", 38.79, -77.12, 38.995, -76.91),
        StateRegion("FL", "Florida", 24.40, -87.63, 31.00, -79.97),
        StateRegion("GA", "Georgia", 30.36, -85.61, 35.00, -80.84),
        StateRegion("HI", "Hawaii", 18.91, -160.25, 22.24, -154.81),
        StateRegion("ID", "Idaho", 41.99, -117.24, 49.00, -111.04),
        StateRegion("IL", "Illinois", 36.97, -91.51, 42.51, -87.02),
        StateRegion("IN", "Indiana", 37.77, -88.10, 41.76, -84.78),
        StateRegion("IA", "Iowa", 40.38, -96.64, 43.50, -90.14),
        StateRegion("KS", "Kansas", 36.99, -102.05, 40.00, -94.59),
        StateRegion("KY", "Kentucky", 36.50, -89.57, 39.15, -81.96),
        StateRegion("LA", "Louisiana", 28.93, -94.04, 33.02, -88.82),
        StateRegion("ME", "Maine", 42.98, -71.08, 47.46, -66.95),
        StateRegion("MD", "Maryland", 37.89, -79.49, 39.72, -75.05),
        StateRegion("MA", "Massachusetts", 41.24, -73.51, 42.89, -69.93),
        StateRegion("MI", "Michigan", 41.70, -90.42, 48.31, -82.12),
        StateRegion("MN", "Minnesota", 43.50, -97.24, 49.38, -89.49),
        StateRegion("MS", "Mississippi", 30.17, -91.66, 35.00, -88.10),
        StateRegion("MO", "Missouri", 35.99, -95.77, 40.61, -89.10),
        StateRegion("MT", "Montana", 44.36, -116.05, 49.00, -104.04),
        StateRegion("NE", "Nebraska", 40.00, -104.05, 43.00, -95.31),
        StateRegion("NV", "Nevada", 35.00, -120.01, 42.00, -114.04),
        StateRegion("NH", "New Hampshire", 42.70, -72.56, 45.31, -70.61),
        StateRegion("NJ", "New Jersey", 38.93, -75.56, 41.36, -73.89),
        StateRegion("NM", "New Mexico", 31.33, -109.05, 37.00, -103.00),
        StateRegion("NY", "New York", 40.49, -79.76, 45.02, -71.86),
        StateRegion("NC", "North Carolina", 33.84, -84.32, 36.59, -75.46),
        StateRegion("ND", "North Dakota", 45.94, -104.05, 49.00, -96.55),
        StateRegion("OH", "Ohio", 38.40, -84.82, 42.33, -80.52),
        StateRegion("OK", "Oklahoma", 33.62, -103.00, 37.00, -94.43),
        StateRegion("OR", "Oregon", 41.99, -124.57, 46.29, -116.46),
        StateRegion("PA", "Pennsylvania", 39.72, -80.52, 42.27, -74.69),
        StateRegion("RI", "Rhode Island", 41.15, -71.86, 42.02, -71.12),
        StateRegion("SC", "South Carolina", 32.03, -83.35, 35.22, -78.54),
        StateRegion("SD", "South Dakota", 42.48, -104.06, 45.95, -96.44),
        StateRegion("TN", "Tennessee", 34.98, -90.31, 36.68, -81.65),
        StateRegion("TX", "Texas", 25.84, -106.65, 36.50, -93.51),
        StateRegion("UT", "Utah", 37.00, -114.05, 42.00, -109.04),
        StateRegion("VT", "Vermont", 42.73, -73.44, 45.02, -71.46),
        StateRegion("VA", "Virginia", 36.54, -83.68, 39.47, -75.24),
        StateRegion("WA", "Washington", 45.54, -124.85, 49.00, -116.92),
        StateRegion("WV", "West Virginia", 37.20, -82.64, 40.64, -77.72),
        StateRegion("WI", "Wisconsin", 42.49, -92.89, 47.08, -86.25),
        StateRegion("WY", "Wyoming", 40.99, -111.06, 45.01, -104.05)
    )

    fun findByCodeOrName(query: String): StateRegion? {
        val clean = query.trim()
        if (clean.isEmpty()) return null
        return usStates.firstOrNull {
            it.code.equals(clean, ignoreCase = true) ||
                it.name.equals(clean, ignoreCase = true)
        }
    }

    fun findByCoordinatesFallback(lat: Double, lon: Double): StateRegion? {
        return usStates
            .filter { it.contains(lat, lon) }
            .minByOrNull { it.approxAreaDegSq }
    }

    suspend fun detectStateForLocation(
        context: Context,
        lat: Double,
        lon: Double
    ): StateRegion? {
        if (lat == 0.0 && lon == 0.0) return null

        val geocoded = reverseGeocodeAddress(context, lat, lon)
        if (geocoded != null) {
            val admin = geocoded.adminArea?.trim().orEmpty()
            if (admin.isNotEmpty()) {
                findByCodeOrName(admin)?.let { return it }
                // Non-US state/province: build a full regional bounding box (~2.4 deg x 2.4 deg)
                val code = admin.uppercase(Locale.US)
                    .replace(Regex("[^A-Z0-9]"), "_")
                    .take(12)
                    .ifBlank { "REGION" }
                return StateRegion(
                    code = code,
                    name = admin,
                    southLat = (lat - 1.2).coerceIn(-85.0, 85.0),
                    westLon = (lon - 1.2).coerceIn(-180.0, 180.0),
                    northLat = (lat + 1.2).coerceIn(-85.0, 85.0),
                    eastLon = (lon + 1.2).coerceIn(-180.0, 180.0)
                )
            }
        }

        // Offline / emulator fallback via exact US state bounding box containment
        return findByCoordinatesFallback(lat, lon)
    }

    private suspend fun reverseGeocodeAddress(
        context: Context,
        lat: Double,
        lon: Double
    ): Address? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return withTimeoutOrNull(2500L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                if (cont.isActive) cont.resume(addresses.firstOrNull())
                            }

                            override fun onError(errorMessage: String?) {
                                if (cont.isActive) cont.resume(null)
                            }
                        })
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
                }
            }
        }
    }

    /**
     * Picks an adaptive whole-state zoom ceiling so the entire state boundary caches cleanly
     * without exceeding ~2,600 overview tiles, plus local street-level detail when a coordinate anchor is provided.
     */
    fun computeOptimalZoomRange(region: StateRegion, maxTileBudget: Int = 2600): Pair<Int, Int> {
        val minZoom = 5
        var bestMax = 8
        for (z in 6..12) {
            val total = countTilesForRegion(region, minZoom, z)
            if (total <= maxTileBudget) {
                bestMax = z
            } else {
                break
            }
        }
        return minZoom to bestMax
    }

    fun countTilesForRegion(region: StateRegion, minZoom: Int, maxZoom: Int): Int {
        var total = 0
        for (z in minZoom..maxZoom) {
            val (xMin, yMin, xMax, yMax) = tileBoundsForRegion(region, z)
            total += (xMax - xMin + 1) * (yMax - yMin + 1)
        }
        return total
    }

    fun tileBoundsForRegion(region: StateRegion, zoom: Int): IntArray {
        val x1 = lonToTileX(region.westLon, zoom)
        val x2 = lonToTileX(region.eastLon, zoom)
        val y1 = latToTileY(region.northLat, zoom)
        val y2 = latToTileY(region.southLat, zoom)
        val maxIdx = (1 shl zoom) - 1
        return intArrayOf(
            minOf(x1, x2).coerceIn(0, maxIdx),
            minOf(y1, y2).coerceIn(0, maxIdx),
            maxOf(x1, x2).coerceIn(0, maxIdx),
            maxOf(y1, y2).coerceIn(0, maxIdx)
        )
    }

    fun lonToTileX(lon: Double, zoom: Int): Int {
        val n = 1 shl zoom
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun latToTileY(lat: Double, zoom: Int): Int {
        val clamped = lat.coerceIn(-85.0511, 85.0511)
        val rad = Math.toRadians(clamped)
        val n = 1 shl zoom
        val y = (1.0 - asinh(tan(rad)) / PI) / 2.0 * n
        return floor(y).toInt().coerceIn(0, n - 1)
    }
}
