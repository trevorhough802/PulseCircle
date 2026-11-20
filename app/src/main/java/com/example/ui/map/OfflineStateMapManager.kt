package com.example.ui.map

import android.content.Context
import com.example.data.local.PreferencesManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

data class StateMapDownloadProgress(
    val stateCode: String,
    val stateName: String,
    val completedTiles: Int,
    val totalTiles: Int,
    val isRemoving: Boolean = false
) {
    val fraction: Float
        get() = if (totalTiles > 0) (completedTiles.toFloat() / totalTiles).coerceIn(0f, 1f) else 0f
}

/**
 * Manages whole-state offline OSM tile downloads, dual Home + Current state caching when traveling
 * across state lines, and selective per-state map removal in Settings.
 */
class OfflineStateMapManager private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = PreferencesManager(appContext)
    private val operationMutex = Mutex()

    private val _syncProgress = MutableStateFlow<StateMapDownloadProgress?>(null)
    val syncProgress: StateFlow<StateMapDownloadProgress?> = _syncProgress.asStateFlow()

    private val _currentDetectedState = MutableStateFlow<StateRegion?>(null)
    val currentDetectedState: StateFlow<StateRegion?> = _currentDetectedState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private var lastCheckedCoords: Pair<Double, Double>? = null
    private val activeRequestedCodes = HashSet<String>()

    fun onLocationUpdated(
        latitude: Double,
        longitude: Double,
        isOnline: Boolean,
        autoCacheEnabled: Boolean
    ) {
        if (latitude == 0.0 && longitude == 0.0) return
        val last = lastCheckedCoords
        if (last != null) {
            val movedDeg = kotlin.math.abs(last.first - latitude) + kotlin.math.abs(last.second - longitude)
            if (movedDeg < 0.05 && _currentDetectedState.value != null) {
                // Still same immediate area; only trigger if online + autoCache needs missing states
                if (!isOnline || !autoCacheEnabled) return
            }
        }
        lastCheckedCoords = latitude to longitude

        scope.launch {
            val detected = StateRegionCatalog.detectStateForLocation(appContext, latitude, longitude)
                ?: return@launch
            _currentDetectedState.value = detected

            val currentPrefs = prefs.preferencesFlow.first()
            var homeCode = currentPrefs.homeStateCode
            if (homeCode.isBlank()) {
                prefs.setHomeState(detected.code, detected.name)
                homeCode = detected.code
            }

            if (!isOnline || !autoCacheEnabled) return@launch

            val downloadedCodes = currentPrefs.downloadedStateMaps.map { it.code.uppercase() }.toSet()
            val toDownload = mutableListOf<StateRegion>()

            if (detected.code.uppercase() !in downloadedCodes &&
                detected.code.uppercase() !in activeRequestedCodes
            ) {
                toDownload += detected
            }

            // If user is in a different state than their home state, ensure home state is ALSO downloaded
            if (!homeCode.equals(detected.code, ignoreCase = true) &&
                homeCode.uppercase() !in downloadedCodes &&
                homeCode.uppercase() !in activeRequestedCodes
            ) {
                StateRegionCatalog.findByCodeOrName(homeCode)?.let { homeRegion ->
                    toDownload += homeRegion
                }
            }

            if (toDownload.isNotEmpty()) {
                downloadStatesInternal(
                    regions = toDownload,
                    anchorLat = latitude,
                    anchorLon = longitude
                )
            }
        }
    }

    fun downloadSelectedStates(
        regions: List<StateRegion>,
        anchorLat: Double? = null,
        anchorLon: Double? = null
    ) {
        if (regions.isEmpty()) return
        scope.launch {
            downloadStatesInternal(regions, anchorLat, anchorLon)
        }
    }

    fun removeStateMaps(codes: Set<String>) {
        if (codes.isEmpty()) return
        scope.launch {
            operationMutex.withLock {
                val upperCodes = codes.map { it.uppercase() }.toSet()
                val existing = prefs.getDownloadedStateMaps()
                val toDelete = existing.filter { it.code.uppercase() in upperCodes }
                val remaining = existing.filterNot { it.code.uppercase() in upperCodes }
                if (toDelete.isEmpty()) return@withLock

                val writer = SqlTileWriter()
                try {
                    val tileSource = TileSourceFactory.MAPNIK
                    val remainingRegions = remaining.map { it.toStateRegion() }
                    for (mapEntry in toDelete) {
                        val region = mapEntry.toStateRegion()
                        _syncProgress.value = StateMapDownloadProgress(
                            stateCode = mapEntry.code,
                            stateName = mapEntry.name,
                            completedTiles = 0,
                            totalTiles = mapEntry.tileCount.coerceAtLeast(1),
                            isRemoving = true
                        )
                        var removedCount = 0
                        for (z in mapEntry.minZoom..mapEntry.maxZoom) {
                            val (xMin, yMin, xMax, yMax) = StateRegionCatalog.tileBoundsForRegion(region, z)
                            for (x in xMin..xMax) {
                                for (y in yMin..yMax) {
                                    // Preserve tiles shared by any remaining downloaded state
                                    val neededByOther = remainingRegions.any { other ->
                                        val (oxMin, oyMin, oxMax, oyMax) = StateRegionCatalog.tileBoundsForRegion(other, z)
                                        x in oxMin..oxMax && y in oyMin..oyMax
                                    }
                                    if (!neededByOther) {
                                        val idx = MapTileIndex.getTileIndex(z, x, y)
                                        runCatching { writer.remove(tileSource, idx) }
                                    }
                                    removedCount++
                                }
                            }
                        }
                    }
                    prefs.removeDownloadedStateMaps(upperCodes)
                    _statusMessage.value = if (toDelete.size == 1) {
                        "Removed offline map for ${toDelete.first().name}"
                    } else {
                        "Removed ${toDelete.size} offline state maps"
                    }
                } finally {
                    runCatching { writer.onDetach() }
                    _syncProgress.value = null
                }
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    private suspend fun downloadStatesInternal(
        regions: List<StateRegion>,
        anchorLat: Double?,
        anchorLon: Double?
    ) {
        val codes = regions.map { it.code.uppercase() }
        synchronized(activeRequestedCodes) {
            activeRequestedCodes.addAll(codes)
        }
        try {
            operationMutex.withLock {
                val writer = SqlTileWriter()
                val tileSource = TileSourceFactory.MAPNIK
                val expirationMillis = System.currentTimeMillis() + 30L * 24L * 60L * 60L * 1000L
                val semaphore = Semaphore(4)

                try {
                    for (region in regions) {
                        val (minZoom, maxZoom) = StateRegionCatalog.computeOptimalZoomRange(region)
                        val tileKeys = LinkedHashSet<Long>()

                        // 1. Full state boundary overview tiles (zoom 5..maxZoom)
                        for (z in minZoom..maxZoom) {
                            val (xMin, yMin, xMax, yMax) = StateRegionCatalog.tileBoundsForRegion(region, z)
                            for (x in xMin..xMax) {
                                for (y in yMin..yMax) {
                                    tileKeys.add(MapTileIndex.getTileIndex(z, x, y))
                                }
                            }
                        }

                        // 2. High-detail local street corridor (~20km) around user's current fix or state center
                        val detailLat = if (anchorLat != null && anchorLon != null && region.contains(anchorLat, anchorLon)) {
                            anchorLat
                        } else {
                            region.centerLat
                        }
                        val detailLon = if (anchorLat != null && anchorLon != null && region.contains(anchorLat, anchorLon)) {
                            anchorLon
                        } else {
                            region.centerLon
                        }
                        val localBox = StateRegion(
                            code = region.code,
                            name = region.name,
                            southLat = (detailLat - 0.16).coerceIn(-85.0, 85.0),
                            westLon = (detailLon - 0.16).coerceIn(-180.0, 180.0),
                            northLat = (detailLat + 0.16).coerceIn(-85.0, 85.0),
                            eastLon = (detailLon + 0.16).coerceIn(-180.0, 180.0)
                        )
                        val localStartZoom = (maxZoom + 1).coerceAtMost(14)
                        for (z in localStartZoom..14) {
                            val (xMin, yMin, xMax, yMax) = StateRegionCatalog.tileBoundsForRegion(localBox, z)
                            for (x in xMin..xMax) {
                                for (y in yMin..yMax) {
                                    tileKeys.add(MapTileIndex.getTileIndex(z, x, y))
                                }
                            }
                        }

                        val totalTiles = tileKeys.size
                        val completed = AtomicInteger(0)
                        val bytesWritten = AtomicInteger(0)

                        _syncProgress.value = StateMapDownloadProgress(
                            stateCode = region.code,
                            stateName = region.name,
                            completedTiles = 0,
                            totalTiles = totalTiles
                        )

                        coroutineScope {
                            tileKeys.chunked(32).forEach { batch ->
                                batch.map { tileIndex ->
                                    async(Dispatchers.IO) {
                                        semaphore.withPermit {
                                            try {
                                                if (writer.exists(tileSource, tileIndex)) {
                                                    bytesWritten.addAndGet(14_000)
                                                } else {
                                                    val urlStr = tileSource.getTileURLString(tileIndex)
                                                    val bytes = downloadTileBytes(urlStr)
                                                    if (bytes != null && bytes.isNotEmpty()) {
                                                        writer.saveFile(
                                                            tileSource,
                                                            tileIndex,
                                                            ByteArrayInputStream(bytes),
                                                            expirationMillis
                                                        )
                                                        bytesWritten.addAndGet(bytes.size)
                                                    }
                                                }
                                            } catch (ce: CancellationException) {
                                                throw ce
                                            } catch (_: Exception) {
                                                // Continue caching remaining state tiles
                                            } finally {
                                                val done = completed.incrementAndGet()
                                                if (done % 12 == 0 || done == totalTiles) {
                                                    _syncProgress.value = StateMapDownloadProgress(
                                                        stateCode = region.code,
                                                        stateName = region.name,
                                                        completedTiles = done,
                                                        totalTiles = totalTiles
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }.awaitAll()
                            }
                        }

                        val estimatedBytes = bytesWritten.get().toLong().coerceAtLeast(totalTiles * 12_000L)
                        prefs.upsertDownloadedStateMap(
                            DownloadedStateMap(
                                code = region.code,
                                name = region.name,
                                southLat = region.southLat,
                                westLon = region.westLon,
                                northLat = region.northLat,
                                eastLon = region.eastLon,
                                minZoom = minZoom,
                                maxZoom = maxZoom,
                                tileCount = totalTiles,
                                sizeBytes = estimatedBytes,
                                downloadedAtMillis = System.currentTimeMillis()
                            )
                        )
                        _statusMessage.value = "Cached offline map for ${region.name} (${totalTiles} tiles)"
                    }
                } finally {
                    runCatching { writer.onDetach() }
                    _syncProgress.value = null
                }
            }
        } finally {
            synchronized(activeRequestedCodes) {
                activeRequestedCodes.removeAll(codes.toSet())
            }
        }
    }

    private fun downloadTileBytes(urlStr: String): ByteArray? {
        val conn = (URL(urlStr).openConnection() as? HttpURLConnection) ?: return null
        return try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "${appContext.packageName}/2.0")
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            conn.instanceFollowRedirects = true
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: OfflineStateMapManager? = null

        fun getInstance(context: Context): OfflineStateMapManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: OfflineStateMapManager(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }
}
