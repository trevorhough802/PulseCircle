package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonPinCircle
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.remote.ActivityStatus
import com.example.data.remote.Circle
import com.example.data.remote.DecryptedActivityLog
import com.example.data.remote.LogEventType
import com.example.ui.components.AmbientBackdrop
import com.example.ui.components.BatteryMeterChip
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.theme.LocalLiquidGlass
import kotlin.math.roundToInt

@Composable
fun ActivityLogsScreen(
    activeCircle: Circle?,
    logs: List<DecryptedActivityLog>,
    onShowMemberTrailOnMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    val haptic = LocalHapticFeedback.current
    var selectedFilter by remember { mutableStateOf<LogEventType?>(null) }

    val filteredLogs = remember(logs, selectedFilter) {
        if (selectedFilter == null) logs else logs.filter { it.eventType == selectedFilter }
    }
    val peakSpeedKmh = remember(logs) {
        logs.maxOfOrNull { it.payload.speedKmh }?.roundToInt() ?: 0
    }
    val alertCount = remember(logs) {
        logs.count { it.eventType != LogEventType.LOCATION_PING }
    }

    AmbientBackdrop(modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Activity History",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = activeCircle?.let { "${it.name} • ${logs.size} encrypted entries" }
                                ?: "No active circle",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    LiquidGlassPill(
                        text = "E2EE Logs",
                        icon = Icons.Rounded.Lock,
                        tint = MaterialTheme.colorScheme.primary,
                        dotColor = glass.liveGreen,
                        pulsingDot = logs.isNotEmpty()
                    )
                }
            }

            // Telemetry Summary Strip
            item {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentGlow = MaterialTheme.colorScheme.primary,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SummaryStatColumn(
                            value = "${logs.size}",
                            label = "Events",
                            accent = MaterialTheme.colorScheme.primary
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(28.dp)
                                .background(glass.borderSubtle)
                        )
                        SummaryStatColumn(
                            value = "$peakSpeedKmh km/h",
                            label = "Peak Speed",
                            accent = MaterialTheme.colorScheme.secondary
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(28.dp)
                                .background(glass.borderSubtle)
                        )
                        SummaryStatColumn(
                            value = "$alertCount",
                            label = "Zone Alerts",
                            accent = if (alertCount > 0) glass.offlineAmber else glass.liveGreen
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedFilter == null,
                            onClick = { selectedFilter = null },
                            label = { Text("All") }
                        )
                    }
                    items(LogEventType.entries) { eventType ->
                        FilterChip(
                            selected = selectedFilter == eventType,
                            onClick = {
                                selectedFilter = if (selectedFilter == eventType) null else eventType
                            },
                            label = { Text(eventType.label) }
                        )
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item {
                    LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "No Location Logs Yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Historical trips, speeds, zone entries, and battery events are AES-256-GCM encrypted and logged automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(filteredLogs, key = { _, item -> item.id }) { index, log ->
                    val icon = when (log.eventType) {
                        LogEventType.LOW_BATTERY -> Icons.Rounded.BatteryAlert
                        LogEventType.ZONE_ENTER, LogEventType.ZONE_EXIT, LogEventType.PROXIMITY_ALERT ->
                            Icons.Rounded.NotificationsActive
                        LogEventType.LOCATION_PING -> when (log.activityStatus) {
                            ActivityStatus.DRIVING -> Icons.Rounded.DirectionsCar
                            ActivityStatus.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
                            ActivityStatus.STILL -> Icons.Rounded.PersonPinCircle
                        }
                    }
                    val accent = when (log.eventType) {
                        LogEventType.LOW_BATTERY -> glass.urgentCoral
                        LogEventType.ZONE_ENTER -> glass.liveGreen
                        LogEventType.ZONE_EXIT, LogEventType.PROXIMITY_ALERT -> MaterialTheme.colorScheme.secondary
                        LogEventType.LOCATION_PING -> MaterialTheme.colorScheme.primary
                    }
                    val isLast = index == filteredLogs.lastIndex

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Timeline node + vertical glowing connector rail
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 14.dp)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.16f))
                                    .border(1.dp, accent.copy(alpha = 0.55f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = log.eventType.label,
                                    tint = accent,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            if (!isLast) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .weight(1f)
                                        .padding(top = 4.dp)
                                        .background(glass.borderSubtle)
                                )
                            }
                        }

                        LiquidGlassCard(
                            modifier = Modifier
                                .weight(1f)
                                .testTag("activity_log_item_${log.id}"),
                            accentGlow = accent,
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${log.memberName} • ${log.eventType.label}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = log.payload.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = DateUtils.getRelativeTimeSpanString(
                                            log.createdAtMillis,
                                            System.currentTimeMillis(),
                                            DateUtils.SECOND_IN_MILLIS
                                        ).toString(),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = "${log.activityStatus.label} • ${log.payload.speedKmh.roundToInt()} km/h",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                        BatteryMeterChip(
                                            level = log.payload.batteryLevel,
                                            charging = false
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (log.pendingSync) {
                                            Text(
                                                text = "Offline",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = glass.offlineAmber,
                                                modifier = Modifier.padding(end = 6.dp)
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onShowMemberTrailOnMap(log.userId)
                                            },
                                            shape = CircleShape,
                                            colors = ButtonDefaults.textButtonColors(
                                                containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                                contentColor = MaterialTheme.colorScheme.primary
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Route,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.size(4.dp))
                                            Text("Trail", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryStatColumn(
    value: String,
    label: String,
    accent: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accent
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

