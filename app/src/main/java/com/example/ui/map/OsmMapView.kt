package com.example.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.remote.ActivityStatus
import com.example.data.remote.DecryptedActivityLog
import com.example.data.remote.LiveMemberState
import com.example.data.remote.ZonePayload
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File
import kotlin.math.roundToInt

data class OfflineCacheStats(
    val tileCount: Int,
    val cacheSizeMb: Double
)

object MapOfflineHelper {
    fun readCacheStats(context: Context): OfflineCacheStats {
        val dir = File(context.filesDir, "osmdroid_tiles")
        if (!dir.exists()) return OfflineCacheStats(0, 0.0)
        var bytes = 0L
        var files = 0
        dir.walkTopDown().filter { it.isFile }.forEach {
            bytes += it.length()
            files++
        }
        val approxTiles = (bytes / 18_000L).toInt().coerceAtLeast(if (bytes > 0) 1 else 0)
        return OfflineCacheStats(
            tileCount = approxTiles,
            cacheSizeMb = bytes / (1024.0 * 1024.0)
        )
    }

    fun clearTileCache(context: Context) {
        val dir = File(context.filesDir, "osmdroid_tiles")
        if (dir.exists()) {
            dir.deleteRecursively()
            dir.mkdirs()
        }
    }

    fun cacheVisibleRegion(
        mapView: MapView,
        minZoom: Int = 12,
        maxZoom: Int = 16,
        onProgress: (Int, Int) -> Unit,
        onComplete: (Int) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val box: BoundingBox = mapView.boundingBox
            val cacheManager = CacheManager(mapView)
            cacheManager.downloadAreaAsync(
                mapView.context,
                box,
                minZoom,
                maxZoom,
                object : CacheManager.CacheManagerCallback {
                    override fun onTaskComplete() {
                        onComplete(0)
                    }

                    override fun updateProgress(
                        progress: Int,
                        currentZoomLevel: Int,
                        zoomMin: Int,
                        zoomMax: Int
                    ) {
                        val total = cacheManager.possibleTilesInArea(box, zoomMin, zoomMax)
                        onProgress(progress, total.coerceAtLeast(1))
                    }

                    override fun downloadStarted() {}

                    override fun setPossibleTilesInArea(total: Int) {
                        onProgress(0, total.coerceAtLeast(1))
                    }

                    override fun onTaskFailed(errors: Int) {
                        onError("Cached with $errors tile errors (check connection)")
                    }
                }
            )
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "Failed to cache map area")
        }
    }
}

private class MapOverlayState(
    val eventsOverlay: MapEventsOverlay
) {
    val zonePolygons = LinkedHashMap<String, Pair<String, Polygon>>()
    var trailSignature: String = ""
    var trailPolyline: Polyline? = null
    val memberMarkers = LinkedHashMap<String, Marker>()
    val memberIconSignatures = HashMap<String, String>()
    val memberTargetGeo = HashMap<String, GeoPoint>()
    val memberAnimators = HashMap<String, android.animation.ValueAnimator>()
    var latestZoneTapCallback: (Double, Double) -> Unit = { _, _ -> }
    var latestMemberTapCallback: (LiveMemberState) -> Unit = {}
}

@Composable
fun OsmMapView(
    members: List<LiveMemberState>,
    zones: List<ZonePayload>,
    trailLogs: List<DecryptedActivityLog>,
    selectedMemberUid: String?,
    focusTarget: GeoPoint?,
    isDarkTheme: Boolean,
    isOnline: Boolean,
    currentUserId: String,
    onMapViewReady: (MapView) -> Unit,
    onMapTapForZone: (Double, Double) -> Unit,
    onMemberMarkerTap: (LiveMemberState) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCenteredInitial by remember { mutableStateOf(false) }

    val mapView = remember(context) {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(15.0)
            // Default starting anchor (San Francisco) until first GPS fix arrives
            controller.setCenter(GeoPoint(37.7749, -122.4194))
        }
    }

    val overlayState = remember(mapView) {
        lateinit var holder: MapOverlayState
        val receiver = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                holder.latestZoneTapCallback(p.latitude, p.longitude)
                return true
            }

            override fun longPressHelper(p: GeoPoint): Boolean {
                holder.latestZoneTapCallback(p.latitude, p.longitude)
                return true
            }
        }
        holder = MapOverlayState(MapEventsOverlay(receiver))
        mapView.overlays.add(holder.eventsOverlay)
        holder
    }
    overlayState.latestZoneTapCallback = onMapTapForZone
    overlayState.latestMemberTapCallback = onMemberMarkerTap

    DisposableEffect(mapView) {
        onMapViewReady(mapView)
        onDispose {
            overlayState.memberAnimators.values.forEach { it.cancel() }
            overlayState.memberAnimators.clear()
            mapView.onDetach()
        }
    }

    LaunchedEffect(isOnline) {
        mapView.setUseDataConnection(isOnline)
    }

    LaunchedEffect(isDarkTheme) {
        if (isDarkTheme) {
            // High-contrast midnight obsidian color-matrix filter works seamlessly on BOTH live & offline cached OSM tiles
            val invertAndTint = ColorMatrix(
                floatArrayOf(
                    -0.88f, 0f, 0f, 0f, 232f,
                    0f, -0.85f, 0f, 0f, 238f,
                    0f, 0f, -0.76f, 0f, 252f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            mapView.overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(invertAndTint))
        } else {
            mapView.overlayManager.tilesOverlay.setColorFilter(null)
        }
        mapView.invalidate()
    }

    LaunchedEffect(focusTarget) {
        if (focusTarget != null) {
            mapView.controller.animateTo(focusTarget, 16.0, 450L)
        }
    }

    LaunchedEffect(members) {
        if (!hasCenteredInitial && members.isNotEmpty()) {
            val self = members.firstOrNull { it.userId == currentUserId } ?: members.first()
            if (self.latitude != 0.0 || self.longitude != 0.0) {
                mapView.controller.animateTo(GeoPoint(self.latitude, self.longitude), 15.5, 400L)
                hasCenteredInitial = true
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            var overlaysChanged = false

            // 1. Diff Geofence Zone polygons without clearing unchanged overlays
            val incomingZoneIds = zones.map { it.id }.toSet()
            val removedZoneIds = overlayState.zonePolygons.keys.filter { it !in incomingZoneIds }
            for (zid in removedZoneIds) {
                overlayState.zonePolygons.remove(zid)?.second?.let {
                    view.overlays.remove(it)
                    overlaysChanged = true
                }
            }
            for (zone in zones) {
                val sig = "${zone.latitude}|${zone.longitude}|${zone.radiusMeters}|${zone.colorHex}|${zone.name}"
                val existing = overlayState.zonePolygons[zone.id]
                if (existing == null || existing.first != sig) {
                    existing?.second?.let { view.overlays.remove(it) }
                    val baseColor = try {
                        android.graphics.Color.parseColor(zone.colorHex)
                    } catch (_: Exception) {
                        android.graphics.Color.parseColor("#2DD4BF")
                    }
                    val polygon = Polygon(view).apply {
                        points = Polygon.pointsAsCircle(
                            GeoPoint(zone.latitude, zone.longitude),
                            zone.radiusMeters
                        )
                        fillPaint.color = (baseColor and 0x00FFFFFF) or 0x26000000
                        outlinePaint.color = baseColor
                        outlinePaint.strokeWidth = 4f
                        title = "${zone.name} (${zone.radiusMeters.roundToInt()}m)"
                    }
                    overlayState.zonePolygons[zone.id] = sig to polygon
                    view.overlays.add(polygon)
                    overlaysChanged = true
                }
            }

            // 2. Historical breadcrumb trail polyline (only updated when trail changes)
            val trailPoints = if (selectedMemberUid != null) {
                trailLogs
                    .filter { it.userId == selectedMemberUid && (it.payload.latitude != 0.0 || it.payload.longitude != 0.0) }
                    .sortedBy { it.createdAtMillis }
                    .map { GeoPoint(it.payload.latitude, it.payload.longitude) }
            } else {
                emptyList()
            }
            val newTrailSig = if (selectedMemberUid != null && trailPoints.size >= 2) {
                "$selectedMemberUid|${trailPoints.size}|${trailPoints.last().latitude}|${trailPoints.last().longitude}"
            } else {
                ""
            }
            if (newTrailSig != overlayState.trailSignature) {
                overlayState.trailPolyline?.let {
                    view.overlays.remove(it)
                    overlaysChanged = true
                }
                overlayState.trailPolyline = null
                overlayState.trailSignature = newTrailSig
                if (trailPoints.size >= 2) {
                    val polyline = Polyline(view).apply {
                        setPoints(trailPoints)
                        outlinePaint.color = android.graphics.Color.parseColor("#38BDF8")
                        outlinePaint.strokeWidth = 8f
                    }
                    overlayState.trailPolyline = polyline
                    view.overlays.add(polyline)
                    overlaysChanged = true
                }
            }

            // 3. Persistent Live Member Markers with smooth sub-second position interpolation
            val validMembers = members.filter { it.latitude != 0.0 || it.longitude != 0.0 }
            val activeMemberIds = validMembers.map { it.userId }.toSet()
            val staleMemberIds = overlayState.memberMarkers.keys.filter { it !in activeMemberIds }
            for (uid in staleMemberIds) {
                overlayState.memberAnimators.remove(uid)?.cancel()
                overlayState.memberIconSignatures.remove(uid)
                overlayState.memberTargetGeo.remove(uid)
                overlayState.memberMarkers.remove(uid)?.let {
                    view.overlays.remove(it)
                    overlaysChanged = true
                }
            }

            for (member in validMembers) {
                val isSelf = member.userId == currentUserId
                val iconSig = "${member.displayName}|${member.activityStatus.name}|${member.speedKmh.roundToInt()}|${member.batteryLevel}|${member.sharingPaused}|$isSelf"
                val newGeo = GeoPoint(member.latitude, member.longitude)

                var marker = overlayState.memberMarkers[member.userId]
                if (marker == null) {
                    marker = Marker(view).apply {
                        position = newGeo
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = createMemberBadgeDrawable(
                            context = context,
                            member = member,
                            isSelf = isSelf
                        )
                    }
                    overlayState.memberMarkers[member.userId] = marker
                    overlayState.memberIconSignatures[member.userId] = iconSig
                    overlayState.memberTargetGeo[member.userId] = newGeo
                    view.overlays.add(marker)
                    overlaysChanged = true
                } else {
                    if (overlayState.memberIconSignatures[member.userId] != iconSig) {
                        marker.icon = createMemberBadgeDrawable(
                            context = context,
                            member = member,
                            isSelf = isSelf
                        )
                        overlayState.memberIconSignatures[member.userId] = iconSig
                    }
                    val prevTarget = overlayState.memberTargetGeo[member.userId]
                    if (prevTarget == null || prevTarget.latitude != newGeo.latitude || prevTarget.longitude != newGeo.longitude) {
                        overlayState.memberTargetGeo[member.userId] = newGeo
                        animateMarkerPosition(
                            mapView = view,
                            marker = marker,
                            target = newGeo,
                            animators = overlayState.memberAnimators,
                            key = member.userId
                        )
                    }
                }

                marker.title = member.displayName
                marker.snippet = "${member.activityStatus.label} • ${member.speedKmh.roundToInt()} km/h • ${member.batteryLevel}%"
                marker.setOnMarkerClickListener { _, _ ->
                    overlayState.latestMemberTapCallback(member)
                    true
                }
            }

            // Ensure member markers render above zone polygons & trails if overlays changed
            if (overlaysChanged) {
                overlayState.memberMarkers.values.forEach { m ->
                    view.overlays.remove(m)
                    view.overlays.add(m)
                }
                view.invalidate()
            } else {
                view.postInvalidateOnAnimation()
            }
        }
    )
}

private fun animateMarkerPosition(
    mapView: MapView,
    marker: Marker,
    target: GeoPoint,
    animators: MutableMap<String, android.animation.ValueAnimator>,
    key: String
) {
    animators.remove(key)?.cancel()
    val start = marker.position ?: run {
        marker.position = target
        return
    }
    val deltaMeters = start.distanceToAsDouble(target)
    if (deltaMeters < 0.25 || deltaMeters > 5000.0) {
        marker.position = target
        mapView.postInvalidateOnAnimation()
        return
    }
    val startLat = start.latitude
    val startLng = start.longitude
    val dLat = target.latitude - startLat
    val dLng = target.longitude - startLng

    val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 320L
        addUpdateListener { anim ->
            val f = anim.animatedValue as Float
            marker.position = GeoPoint(startLat + dLat * f, startLng + dLng * f)
            mapView.postInvalidateOnAnimation()
        }
    }
    animators[key] = animator
    animator.start()
}

private fun createMemberBadgeDrawable(
    context: Context,
    member: LiveMemberState,
    isSelf: Boolean
): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (64 * density).toInt()
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f

    val ringColor = when {
        member.sharingPaused -> android.graphics.Color.parseColor("#94A3B8")
        member.activityStatus == ActivityStatus.DRIVING -> android.graphics.Color.parseColor("#38BDF8")
        member.activityStatus == ActivityStatus.WALKING -> android.graphics.Color.parseColor("#34D399")
        isSelf -> android.graphics.Color.parseColor("#2DD4BF")
        else -> android.graphics.Color.parseColor("#A78BFA")
    }

    // Outer pulse halo
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = (ringColor and 0x00FFFFFF) or 0x38000000
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 28 * density, haloPaint)

    // Core dark glass disc
    val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.parseColor("#0D1628")
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, 20 * density, discPaint)

    // Colored ring
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ringColor
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    canvas.drawCircle(cx, cy, 20 * density, strokePaint)

    // Initials
    val initials = member.displayName
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "M" }

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 13f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(initials, cx, textY, textPaint)

    // Battery / speed pill badge at bottom
    val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (member.batteryLevel <= 20) {
            android.graphics.Color.parseColor("#FB7185")
        } else {
            android.graphics.Color.parseColor("#0F172A")
        }
    }
    val badgeRect = android.graphics.RectF(
        cx - 18 * density,
        cy + 14 * density,
        cx + 18 * density,
        cy + 27 * density
    )
    canvas.drawRoundRect(badgeRect, 7 * density, 7 * density, badgeBg)

    val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = 8.5f * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    val badgeLabel = if (member.activityStatus == ActivityStatus.DRIVING) {
        "${member.speedKmh.roundToInt()}km/h"
    } else {
        "${member.batteryLevel}%"
    }
    val badgeY = badgeRect.centerY() - (badgeText.descent() + badgeText.ascent()) / 2f
    canvas.drawText(badgeLabel, cx, badgeY, badgeText)

    return BitmapDrawable(context.resources, bitmap)
}
