package com.example.location

import android.content.Context
import com.example.data.remote.LiveMemberState
import com.example.data.remote.LogEventType
import com.example.data.remote.ZonePayload
import com.example.notifications.AlertNotificationManager
import kotlin.math.roundToInt

data class LiveAlertEvent(
    val id: String,
    val title: String,
    val message: String,
    val memberUid: String,
    val memberName: String,
    val eventType: LogEventType,
    val zoneName: String,
    val timestampMillis: Long
)

/**
 * Evaluates custom Geofence Zone Enter/Exit transitions, real-time member proximity,
 * and low-battery states in real time (both online and offline using Room-cached zones).
 */
class GeofenceAndProximityEngine(private val context: Context) {

    // Track per (memberUid:zoneId) inside state so alerts fire on transitions only
    private val insideZoneMap = mutableMapOf<String, Boolean>()
    // Track per memberUid proximity alert state
    private val nearbyMemberMap = mutableMapOf<String, Boolean>()
    // Track per memberUid low battery alert cooldown
    private val lowBatteryNotified = mutableSetOf<String>()

    fun evaluate(
        currentUserId: String,
        members: List<LiveMemberState>,
        zones: List<ZonePayload>,
        proximityRadiusMeters: Float
    ): List<LiveAlertEvent> {
        val alerts = mutableListOf<LiveAlertEvent>()
        val now = System.currentTimeMillis()
        val selfMember = members.firstOrNull { it.userId == currentUserId }

        for (member in members) {
            if (member.sharingPaused) continue

            // 1. Evaluate custom Geofence Zones
            for (zone in zones) {
                val key = "${member.userId}:${zone.id}"
                val dist = LocationAndTelemetryManager.haversineMeters(
                    member.latitude,
                    member.longitude,
                    zone.latitude,
                    zone.longitude
                )
                val isInside = dist <= zone.radiusMeters
                val wasInside = insideZoneMap[key]

                if (wasInside == null) {
                    insideZoneMap[key] = isInside
                } else if (wasInside != isInside) {
                    insideZoneMap[key] = isInside
                    if (isInside && zone.alertOnEnter) {
                        val title = "${member.displayName} arrived at ${zone.name}"
                        val body = "Entered ${zone.name} • Battery ${member.batteryLevel}%"
                        AlertNotificationManager.sendZoneOrProximityAlert(context, title, body)
                        alerts += LiveAlertEvent(
                            id = "${key}_enter_$now",
                            title = title,
                            message = body,
                            memberUid = member.userId,
                            memberName = member.displayName,
                            eventType = LogEventType.ZONE_ENTER,
                            zoneName = zone.name,
                            timestampMillis = now
                        )
                    } else if (!isInside && zone.alertOnExit) {
                        val title = "${member.displayName} left ${zone.name}"
                        val body = "Exited ${zone.name} • ${member.activityStatus.label}"
                        AlertNotificationManager.sendZoneOrProximityAlert(context, title, body)
                        alerts += LiveAlertEvent(
                            id = "${key}_exit_$now",
                            title = title,
                            message = body,
                            memberUid = member.userId,
                            memberName = member.displayName,
                            eventType = LogEventType.ZONE_EXIT,
                            zoneName = zone.name,
                            timestampMillis = now
                        )
                    }
                }
            }

            // 2. Evaluate Real-Time Proximity Alerts relative to current user
            if (selfMember != null && member.userId != currentUserId) {
                val distToSelf = LocationAndTelemetryManager.haversineMeters(
                    selfMember.latitude,
                    selfMember.longitude,
                    member.latitude,
                    member.longitude
                )
                val isNear = distToSelf <= proximityRadiusMeters
                val wasNear = nearbyMemberMap[member.userId]
                if (wasNear == null) {
                    nearbyMemberMap[member.userId] = isNear
                } else if (!wasNear && isNear) {
                    nearbyMemberMap[member.userId] = true
                    val distRounded = distToSelf.roundToInt()
                    val title = "${member.displayName} is nearby (${distRounded}m)"
                    val body = "${member.displayName} is within ${proximityRadiusMeters.roundToInt()}m of you."
                    AlertNotificationManager.sendZoneOrProximityAlert(context, title, body)
                    alerts += LiveAlertEvent(
                        id = "prox_${member.userId}_$now",
                        title = title,
                        message = body,
                        memberUid = member.userId,
                        memberName = member.displayName,
                        eventType = LogEventType.PROXIMITY_ALERT,
                        zoneName = "Nearby",
                        timestampMillis = now
                    )
                } else if (wasNear && !isNear) {
                    nearbyMemberMap[member.userId] = false
                }
            }

            // 3. Low-battery monitoring alert (<= 15% and not charging)
            if (member.batteryLevel <= 15 && !member.charging) {
                if (lowBatteryNotified.add(member.userId)) {
                    val title = "${member.displayName}'s battery is at ${member.batteryLevel}%"
                    val body = "Low battery alert • Last seen ${member.placeLabel.ifBlank { "on the move" }}"
                    AlertNotificationManager.sendZoneOrProximityAlert(context, title, body, isUrgent = true)
                    alerts += LiveAlertEvent(
                        id = "bat_${member.userId}_$now",
                        title = title,
                        message = body,
                        memberUid = member.userId,
                        memberName = member.displayName,
                        eventType = LogEventType.LOW_BATTERY,
                        zoneName = "",
                        timestampMillis = now
                    )
                }
            } else if (member.batteryLevel >= 25 || member.charging) {
                lowBatteryNotified.remove(member.userId)
            }
        }

        return alerts
    }
}
