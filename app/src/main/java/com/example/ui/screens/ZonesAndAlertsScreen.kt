package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.ShareLocation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.remote.Circle
import com.example.data.remote.ZonePayload
import com.example.location.DeviceTelemetry
import com.example.location.LiveAlertEvent
import com.example.ui.PulseViewModel
import com.example.ui.components.AmbientBackdrop
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.theme.LocalLiquidGlass
import kotlin.math.roundToInt

@Composable
fun ZonesAndAlertsScreen(
    viewModel: PulseViewModel,
    activeCircle: Circle?,
    zones: List<ZonePayload>,
    alerts: List<LiveAlertEvent>,
    proximityMeters: Float,
    telemetry: DeviceTelemetry?,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    val haptic = LocalHapticFeedback.current
    var showCreateDialog by remember { mutableStateOf(false) }

    AmbientBackdrop(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Geofences & Alerts",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = activeCircle?.let { "${it.name} • ${zones.size} active zones" }
                                ?: "Join or create a circle first",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LiquidGlassPill(
                        text = "Radar Active",
                        icon = Icons.Rounded.Radar,
                        dotColor = glass.liveGreen,
                        pulsingDot = true
                    )
                }
            }

            // Animated Radar Hero Card
            item {
                GeofenceRadarHeroCard(
                    activeZonesCount = zones.size,
                    proximityMeters = proximityMeters,
                    recentAlertsCount = alerts.size
                )
            }

            if (!hasNotificationPermission) {
                item {
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentGlow = MaterialTheme.colorScheme.secondary
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Enable Push Alerts",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Allow notifications for real-time zone arrivals, exits, and proximity alerts.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = onRequestNotificationPermission,
                                modifier = Modifier.testTag("grant_notifications_button")
                            ) {
                                Text("Allow")
                            }
                        }
                    }
                }
            }

            // Real-Time Proximity Alert Radius Control
            item {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentGlow = MaterialTheme.colorScheme.primary
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "Proximity Alert Radius",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${proximityMeters.roundToInt()} m",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        Text(
                            text = "Trigger a real-time push alert when any circle member comes within ${proximityMeters.roundToInt()} meters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Slider(
                            value = proximityMeters,
                            onValueChange = { viewModel.setProximityAlertMeters(it) },
                            valueRange = 50f..2000f,
                            modifier = Modifier.testTag("proximity_radius_slider")
                        )
                    }
                }
            }

            // Custom Geofence Zones Header
            item {
                Text(
                    text = "Custom User Zones",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            if (zones.isEmpty()) {
                item {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ShareLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No Custom Zones Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Tap + below to create a zone around your current location, or drop a pin directly on the Live Map.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(zones, key = { it.id }) { zone ->
                    val zoneColor = remember(zone.colorHex) {
                        runCatching { Color(android.graphics.Color.parseColor(zone.colorHex)) }
                            .getOrElse { Color(0xFF2DD4BF) }
                    }
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentGlow = zoneColor
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                // Concentric glowing zone target emblem
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(zoneColor.copy(alpha = 0.16f))
                                        .border(1.5.dp, zoneColor.copy(alpha = 0.65f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(zoneColor)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = zone.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ZoneTagChip(
                                            text = "${zone.radiusMeters.roundToInt()}m",
                                            color = zoneColor
                                        )
                                        if (zone.alertOnEnter) {
                                            ZoneTagChip(
                                                text = "Arrival",
                                                color = glass.liveGreen
                                            )
                                        }
                                        if (zone.alertOnExit) {
                                            ZoneTagChip(
                                                text = "Departure",
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${"%.4f".format(zone.latitude)}, ${"%.4f".format(zone.longitude)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (zone.creatorId == viewModel.currentUserId || activeCircle?.ownerId == viewModel.currentUserId) {
                                IconButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.deleteZone(zone.id)
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Delete zone",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recent Triggered Alerts
            if (alerts.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Recent Live Alerts",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                items(alerts, key = { it.id }) { alert ->
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentGlow = glass.offlineAmber,
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = alert.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = alert.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = DateUtils.getRelativeTimeSpanString(
                                    alert.timestampMillis,
                                    System.currentTimeMillis(),
                                    DateUtils.SECOND_IN_MILLIS
                                ).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(76.dp)) }
        }

        if (activeCircle != null) {
            FloatingActionButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showCreateDialog = true
                },
                shape = RoundedCornerShape(18.dp),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .testTag("add_zone_fab")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Create geofence zone")
            }
        }
    }

    if (showCreateDialog) {
        CreateZoneModal(
            defaultLat = telemetry?.latitude ?: 37.7749,
            defaultLng = telemetry?.longitude ?: -122.4194,
            onDismiss = { showCreateDialog = false },
            onConfirm = { name, lat, lng, radius, enter, exit, color ->
                viewModel.createZone(name, lat, lng, radius, enter, exit, color)
                showCreateDialog = false
            }
        )
    }
}

@Composable
private fun GeofenceRadarHeroCard(
    activeZonesCount: Int,
    proximityMeters: Float,
    recentAlertsCount: Int
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val infiniteTransition = rememberInfiniteTransition(label = "radar_sweep")
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_angle"
    )

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentGlow = primary,
        contentPadding = PaddingValues(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Canvas(modifier = Modifier.size(72.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxRadius = size.minDimension / 2f
                drawCircle(
                    color = primary.copy(alpha = 0.22f),
                    radius = maxRadius,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawCircle(
                    color = primary.copy(alpha = 0.18f),
                    radius = maxRadius * 0.64f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = primary.copy(alpha = 0.14f),
                    radius = maxRadius * 0.32f,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                rotate(degrees = sweepAngle, pivot = center) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            0.0f to Color.Transparent,
                            0.75f to Color.Transparent,
                            1.0f to primary.copy(alpha = 0.48f)
                        ),
                        startAngle = 0f,
                        sweepAngle = 95f,
                        useCenter = true
                    )
                }
                drawCircle(
                    color = primary,
                    radius = 4.dp.toPx(),
                    center = center
                )
                if (activeZonesCount > 0) {
                    drawCircle(
                        color = secondary,
                        radius = 3.5.dp.toPx(),
                        center = Offset(center.x + maxRadius * 0.45f, center.y - maxRadius * 0.35f)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Offline Geofence Engine",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Monitors arrivals, departures, and ${proximityMeters.roundToInt()}m proximity offline or online.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ZoneTagChip(text = "$activeZonesCount Zones", color = primary)
                    ZoneTagChip(text = "$recentAlertsCount Alerts", color = secondary)
                }
            }
        }
    }
}

@Composable
private fun ZoneTagChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(0.75.dp, color.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
private fun CreateZoneModal(
    defaultLat: Double,
    defaultLng: Double,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Double, Double, Boolean, Boolean, String) -> Unit
) {
    var name by remember { mutableStateOf("Home Base") }
    var radius by remember { mutableFloatStateOf(250f) }
    var alertEnter by remember { mutableStateOf(true) }
    var alertExit by remember { mutableStateOf(true) }
    var selectedColor by remember { mutableStateOf("#2DD4BF") }
    val palette = listOf("#2DD4BF", "#38BDF8", "#A78BFA", "#FBBF24")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Geofence Zone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 40) name = it },
                    label = { Text("Zone Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("zone_name_input")
                )
                Text(
                    text = "Center: ${"%.4f".format(defaultLat)}, ${"%.4f".format(defaultLng)}",
                    style = MaterialTheme.typography.labelSmall
                )
                Text("Radius: ${radius.roundToInt()} meters", style = MaterialTheme.typography.labelLarge)
                Slider(
                    value = radius,
                    onValueChange = { radius = it },
                    valueRange = 50f..2500f
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alertEnter, onCheckedChange = { alertEnter = it })
                    Text("Alert on Arrival", style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alertExit, onCheckedChange = { alertExit = it })
                    Text("Alert on Departure", style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    palette.forEach { hex ->
                        val c = Color(android.graphics.Color.parseColor(hex))
                        IconButton(
                            onClick = { selectedColor = hex },
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(c.copy(alpha = if (selectedColor == hex) 1f else 0.35f))
                        ) {}
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        name,
                        defaultLat,
                        defaultLng,
                        radius.toDouble(),
                        alertEnter,
                        alertExit,
                        selectedColor
                    )
                },
                enabled = name.trim().isNotEmpty(),
                modifier = Modifier.testTag("confirm_create_zone_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
