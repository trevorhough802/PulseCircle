package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PersonPinCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ThemeMode
import com.example.data.remote.ActivityStatus
import com.example.data.remote.Circle
import com.example.data.remote.DecryptedActivityLog
import com.example.data.remote.LiveMemberState
import com.example.data.remote.ZonePayload
import com.example.location.DeviceTelemetry
import com.example.ui.PulseViewModel
import com.example.ui.UiState
import com.example.ui.components.BatteryMeterChip
import com.example.ui.components.GlassIconButton
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.map.DownloadedStateMap
import com.example.ui.map.MapOfflineHelper
import com.example.ui.map.OsmMapView
import com.example.ui.map.StateMapDownloadProgress
import com.example.ui.map.StateRegion
import com.example.ui.theme.LocalLiquidGlass
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import kotlin.math.roundToInt

@Composable
fun MapHomeScreen(
    viewModel: PulseViewModel,
    circlesState: UiState<List<Circle>>,
    activeCircle: Circle?,
    members: List<LiveMemberState>,
    zones: List<ZonePayload>,
    logs: List<DecryptedActivityLog>,
    telemetry: DeviceTelemetry?,
    isOnline: Boolean,
    pendingSyncCount: Int,
    sharingPaused: Boolean,
    selectedTrailUid: String?,
    themeMode: ThemeMode,
    highFrequencyGps: Boolean,
    lastCloudSyncLatencyMs: Long?,
    homeStateCode: String,
    homeStateName: String,
    currentDetectedState: StateRegion?,
    downloadedStateMaps: List<DownloadedStateMap>,
    offlineMapProgress: StateMapDownloadProgress?,
    hasLocationPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onOpenMapSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val glass = LocalLiquidGlass.current
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var focusTarget by remember { mutableStateOf<GeoPoint?>(null) }
    var circleMenuExpanded by remember { mutableStateOf(false) }

    var showCreateCircleDialog by remember { mutableStateOf(false) }
    var showJoinCircleDialog by remember { mutableStateOf(false) }
    var showOfflineCacheDialog by remember { mutableStateOf(false) }
    var isPlacingZoneOnMap by remember { mutableStateOf(false) }
    var pendingZoneCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-bleed Map
        OsmMapView(
            members = members,
            zones = zones,
            trailLogs = logs,
            selectedMemberUid = selectedTrailUid,
            focusTarget = focusTarget,
            isDarkTheme = glass.isDark,
            isOnline = isOnline,
            currentUserId = viewModel.currentUserId,
            onMapViewReady = { mapViewRef = it },
            onMapTapForZone = { lat, lng ->
                if (isPlacingZoneOnMap && activeCircle != null) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    pendingZoneCoords = lat to lng
                    isPlacingZoneOnMap = false
                }
            },
            onMemberMarkerTap = { member ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                focusTarget = GeoPoint(member.latitude, member.longitude)
            },
            modifier = Modifier.fillMaxSize()
        )

        // Subtle atmospheric edge scrims so HUD & dock read crisply over any map tile
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.background.copy(alpha = if (glass.isDark) 0.78f else 0.58f),
                            Color.Transparent
                        )
                    )
                )
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.background.copy(alpha = if (glass.isDark) 0.82f else 0.62f)
                        )
                    )
                )
        )

        // 2. Top Liquid Glass HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    val circleTitle = activeCircle?.name ?: "No Circle"
                    LiquidGlassPill(
                        text = circleTitle,
                        dotColor = if (isOnline) glass.liveGreen else glass.offlineAmber,
                        pulsingDot = isOnline && activeCircle != null,
                        onClick = { circleMenuExpanded = true },
                        modifier = Modifier.testTag("circle_selector_pill")
                    )
                    DropdownMenu(
                        expanded = circleMenuExpanded,
                        onDismissRequest = { circleMenuExpanded = false }
                    ) {
                        val circles = (circlesState as? UiState.Success)?.data.orEmpty()
                        circles.forEach { circle ->
                            DropdownMenuItem(
                                text = { Text("${circle.name} (${circle.memberUids.size})") },
                                onClick = {
                                    viewModel.selectCircle(circle.id)
                                    circleMenuExpanded = false
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("+ Create New Circle") },
                            onClick = {
                                circleMenuExpanded = false
                                showCreateCircleDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Join with Invite Code") },
                            onClick = {
                                circleMenuExpanded = false
                                showJoinCircleDialog = true
                            }
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val liveLabel = when {
                        !isOnline -> "Offline ($pendingSyncCount)"
                        pendingSyncCount > 0 -> "Syncing $pendingSyncCount"
                        highFrequencyGps && lastCloudSyncLatencyMs != null ->
                            "Turbo • ${lastCloudSyncLatencyMs}ms"
                        highFrequencyGps -> "Turbo 1Hz"
                        else -> "Live"
                    }
                    LiquidGlassPill(
                        text = liveLabel,
                        dotColor = if (isOnline) glass.liveGreen else glass.offlineAmber,
                        pulsingDot = isOnline
                    )
                    GlassIconButton(
                        icon = if (glass.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = "Toggle dark or light map mode",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            viewModel.setThemeMode(if (glass.isDark) ThemeMode.LIGHT else ThemeMode.DARK)
                        },
                        modifier = Modifier.testTag("theme_toggle_button")
                    )
                }
            }

            // E2EE & Speed / Zone Placement Helper Banner
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (activeCircle != null) {
                    item {
                        LiquidGlassPill(
                            text = "E2EE ${activeCircle.keyFingerprint}",
                            icon = Icons.Rounded.Lock,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (telemetry != null) {
                    item {
                        AnimatedContent(
                            targetState = "${(telemetry.speedMps * 3.6).roundToInt()} km/h • ±${telemetry.accuracyMeters.roundToInt()}m",
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "speed_pill_anim"
                        ) { text ->
                            LiquidGlassPill(
                                text = text,
                                icon = Icons.Rounded.Speed,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
                if (offlineMapProgress != null && !offlineMapProgress.isRemoving) {
                    item {
                        LiquidGlassPill(
                            text = "${offlineMapProgress.stateCode} ${(offlineMapProgress.fraction * 100).roundToInt()}%",
                            icon = Icons.Rounded.DownloadForOffline,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isPlacingZoneOnMap) {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentGlow = MaterialTheme.colorScheme.primary,
                    contentPadding = PaddingValues(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Tap anywhere on the map to drop a Geofence Zone",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { isPlacingZoneOnMap = false }) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }

        // 3. Right-side Floating Map Action Rail
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GlassIconButton(
                icon = Icons.Rounded.MyLocation,
                contentDescription = "Center map on my location",
                activeGlow = MaterialTheme.colorScheme.primary,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (!hasLocationPermission) {
                        onRequestLocationPermission()
                    } else if (telemetry != null) {
                        focusTarget = GeoPoint(telemetry.latitude, telemetry.longitude)
                    } else {
                        val self = members.firstOrNull { it.userId == viewModel.currentUserId }
                        if (self != null) {
                            focusTarget = GeoPoint(self.latitude, self.longitude)
                        }
                    }
                },
                modifier = Modifier.testTag("recenter_map_button")
            )
            GlassIconButton(
                icon = Icons.Rounded.DownloadForOffline,
                contentDescription = "Offline map cache manager",
                activeGlow = if (offlineMapProgress != null) MaterialTheme.colorScheme.primary else null,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showOfflineCacheDialog = true
                },
                modifier = Modifier.testTag("offline_map_cache_button")
            )
            if (activeCircle != null) {
                GlassIconButton(
                    icon = Icons.Rounded.AddLocationAlt,
                    contentDescription = "Drop geofence zone on map",
                    tint = if (isPlacingZoneOnMap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    activeGlow = if (isPlacingZoneOnMap) MaterialTheme.colorScheme.primary else null,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isPlacingZoneOnMap = !isPlacingZoneOnMap
                    },
                    modifier = Modifier.testTag("drop_zone_button")
                )
                GlassIconButton(
                    icon = if (sharingPaused) Icons.Rounded.PlayCircle else Icons.Rounded.PauseCircle,
                    contentDescription = if (sharingPaused) "Resume location sharing" else "Pause location sharing",
                    tint = if (sharingPaused) glass.offlineAmber else MaterialTheme.colorScheme.primary,
                    activeGlow = if (sharingPaused) glass.offlineAmber else null,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.toggleSharingPaused()
                    },
                    modifier = Modifier.testTag("toggle_sharing_button")
                )
                GlassIconButton(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share live location",
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.shareLiveLocation(context)
                    },
                    modifier = Modifier.testTag("share_live_location_button")
                )
            }
        }

        // 4. Bottom Dock (Permission prompt, Circle setup, or Live Member Cards)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!hasLocationPermission) {
                LiquidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    accentGlow = MaterialTheme.colorScheme.primary
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Enable Precision GPS",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Share live speed, driving/walking state, and zone alerts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onRequestLocationPermission,
                            modifier = Modifier.testTag("grant_location_button")
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }

            if (activeCircle == null) {
                LiquidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    accentGlow = MaterialTheme.colorScheme.primary
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GroupAdd,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Create or Join an Encrypted Circle",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "Start a private circle for family or friends, or join an existing circle with a 6-character code.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = { showCreateCircleDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("onboarding_create_circle_button")
                            ) {
                                Text("Create Circle")
                            }
                            OutlinedButton(
                                onClick = { showJoinCircleDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("onboarding_join_circle_button")
                            ) {
                                Text("Join Code")
                            }
                        }
                    }
                }
            } else if (members.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(members, key = { it.userId }) { member ->
                        MemberTelemetryGlassCard(
                            member = member,
                            isSelf = member.userId == viewModel.currentUserId,
                            isTrailSelected = selectedTrailUid == member.userId,
                            onFocusMember = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                focusTarget = GeoPoint(member.latitude, member.longitude)
                            },
                            onToggleTrail = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val next = if (selectedTrailUid == member.userId) null else member.userId
                                viewModel.selectMemberForTrail(next)
                            }
                        )
                    }
                }
            } else {
                LiquidGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${activeCircle.name} • Code ${activeCircle.inviteCode}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Waiting for GPS lock or invite friends to see live pins.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.shareCircleInvite(context, activeCircle) },
                            modifier = Modifier.testTag("share_invite_button")
                        ) {
                            Text("Invite")
                        }
                    }
                }
            }
        }
    }

    if (showCreateCircleDialog) {
        CreateCircleDialog(
            onDismiss = { showCreateCircleDialog = false },
            onCreate = { name ->
                viewModel.createCircle(name)
                showCreateCircleDialog = false
            }
        )
    }

    if (showJoinCircleDialog) {
        JoinCircleDialog(
            onDismiss = { showJoinCircleDialog = false },
            onJoin = { code ->
                viewModel.joinCircle(code)
                showJoinCircleDialog = false
            }
        )
    }

    if (pendingZoneCoords != null) {
        val (lat, lng) = pendingZoneCoords!!
        QuickCreateZoneDialog(
            latitude = lat,
            longitude = lng,
            onDismiss = { pendingZoneCoords = null },
            onConfirm = { name, radius, enter, exit ->
                viewModel.createZone(
                    name = name,
                    latitude = lat,
                    longitude = lng,
                    radiusMeters = radius,
                    alertOnEnter = enter,
                    alertOnExit = exit,
                    colorHex = "#2DD4BF"
                )
                pendingZoneCoords = null
            }
        )
    }

    if (showOfflineCacheDialog) {
        OfflineMapCacheDialog(
            isOnline = isOnline,
            homeStateCode = homeStateCode,
            homeStateName = homeStateName,
            currentDetectedState = currentDetectedState,
            downloadedStateMaps = downloadedStateMaps,
            offlineMapProgress = offlineMapProgress,
            onSyncStatesNow = { viewModel.syncCurrentAndHomeStatesNow() },
            onOpenSettings = {
                showOfflineCacheDialog = false
                onOpenMapSettings()
            },
            onDismiss = { showOfflineCacheDialog = false }
        )
    }
}

@Composable
private fun MemberTelemetryGlassCard(
    member: LiveMemberState,
    isSelf: Boolean,
    isTrailSelected: Boolean,
    onFocusMember: () -> Unit,
    onToggleTrail: () -> Unit
) {
    val glass = LocalLiquidGlass.current
    val statusIcon = when (member.activityStatus) {
        ActivityStatus.DRIVING -> Icons.Rounded.DirectionsCar
        ActivityStatus.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
        ActivityStatus.STILL -> Icons.Rounded.PersonPinCircle
    }
    val statusColor = when (member.activityStatus) {
        ActivityStatus.DRIVING -> MaterialTheme.colorScheme.secondary
        ActivityStatus.WALKING -> glass.liveGreen
        ActivityStatus.STILL -> MaterialTheme.colorScheme.primary
    }
    val initials = remember(member.displayName) {
        member.displayName
            .trim()
            .split(" ")
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "U" }
    }

    LiquidGlassCard(
        modifier = Modifier
            .width(248.dp)
            .testTag("member_card_${member.userId}"),
        accentGlow = if (isTrailSelected) MaterialTheme.colorScheme.secondary else statusColor,
        contentPadding = PaddingValues(14.dp),
        onClick = onFocusMember
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gradient Activity Ring Avatar with corner status badge
                Box(modifier = Modifier.size(42.dp)) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        statusColor.copy(alpha = 0.85f),
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.70f)
                                    )
                                )
                            )
                            .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(1.dp, statusColor, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = member.activityStatus.label,
                            tint = statusColor,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isSelf) "${member.displayName} (You)" else member.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = member.placeLabel.ifBlank { member.activityStatus.label },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(statusColor.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${member.activityStatus.label} • ${member.speedKmh.roundToInt()} km/h",
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
                BatteryMeterChip(
                    level = member.batteryLevel,
                    charging = member.charging
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val rel = DateUtils.getRelativeTimeSpanString(
                    member.updatedAtMillis,
                    System.currentTimeMillis(),
                    DateUtils.SECOND_IN_MILLIS
                ).toString()
                Text(
                    text = if (member.pendingSync) "Cached offline" else rel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (member.pendingSync) glass.offlineAmber else MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onToggleTrail,
                    shape = CircleShape,
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = if (isTrailSelected) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)
                        } else {
                            Color.Transparent
                        },
                        contentColor = if (isTrailSelected) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Route,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isTrailSelected) "Hide Path" else "Path",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
fun CreateCircleDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Encrypted Circle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Generates a dedicated AES-256-GCM circle key and invite code.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("Circle Name (e.g. Family, Roadtrip)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_circle_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name) },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_create_circle_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun JoinCircleDialog(
    onDismiss: () -> Unit,
    onJoin: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Join Circle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the 6-character invite code shared by a circle member.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().take(12) },
                    label = { Text("Invite Code") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("join_circle_code_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoin(code) },
                enabled = code.trim().length >= 6,
                modifier = Modifier.testTag("confirm_join_circle_button")
            ) {
                Text("Join")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun QuickCreateZoneDialog(
    latitude: Double,
    longitude: Double,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Boolean, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("Safe Zone") }
    var radius by remember { mutableFloatStateOf(250f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New Geofence Zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Pin: ${"%.4f".format(latitude)}, ${"%.4f".format(longitude)}",
                    style = MaterialTheme.typography.labelSmall
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("Zone Name") },
                    singleLine = true
                )
                Text("Alert Radius: ${radius.roundToInt()} m", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = radius,
                    onValueChange = { radius = it },
                    valueRange = 100f..2000f
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, radius.toDouble(), true, true) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save Zone")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun OfflineMapCacheDialog(
    isOnline: Boolean,
    homeStateCode: String,
    homeStateName: String,
    currentDetectedState: StateRegion?,
    downloadedStateMaps: List<DownloadedStateMap>,
    offlineMapProgress: StateMapDownloadProgress?,
    onSyncStatesNow: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val stats = remember(downloadedStateMaps, offlineMapProgress) {
        MapOfflineHelper.readCacheStats(context)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Offline State Maps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Whole-state caching automatically downloads your current state—plus your Home State whenever you cross state lines.",
                    style = MaterialTheme.typography.bodySmall
                )
                val homeDisplay = if (homeStateName.isNotBlank() && homeStateCode.isNotBlank()) {
                    "$homeStateName ($homeStateCode)"
                } else {
                    homeStateName.ifBlank { "Auto-detect on GPS" }
                }
                val currentDisplay = currentDetectedState?.let { "${it.name} (${it.code})" } ?: "Detecting..."
                Text(
                    text = "Home: $homeDisplay • Current: $currentDisplay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Downloaded States: ${downloadedStateMaps.size} (~${"%.1f".format(stats.cacheSizeMb)} MB cached)",
                    style = MaterialTheme.typography.titleSmall
                )
                if (downloadedStateMaps.isNotEmpty()) {
                    Text(
                        text = downloadedStateMaps.joinToString(" • ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (offlineMapProgress != null) {
                    LinearProgressIndicator(
                        progress = { offlineMapProgress.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (offlineMapProgress.isRemoving) {
                            "Removing ${offlineMapProgress.stateName}..."
                        } else {
                            "Caching ${offlineMapProgress.stateName}: ${offlineMapProgress.completedTiles} / ${offlineMapProgress.totalTiles} tiles"
                        },
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSyncStatesNow,
                enabled = isOnline && offlineMapProgress == null,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.testTag("download_state_maps_button")
            ) {
                Text(if (isOnline) "Sync State Maps" else "Offline")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("open_map_settings_button")
                ) {
                    Text("Manage in Settings")
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}
