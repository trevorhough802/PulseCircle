package com.example.data.remote

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.serialization.Serializable

enum class ActivityStatus(val label: String) {
    STILL("Stationary"),
    WALKING("Walking"),
    DRIVING("Driving");

    companion object {
        fun fromRaw(raw: String?): ActivityStatus {
            return enumValues<ActivityStatus>().firstOrNull { it.name == raw } ?: STILL
        }

        fun fromSpeedMps(speedMps: Double): ActivityStatus {
            return when {
                speedMps >= 5.5 -> DRIVING // ~20 km/h+
                speedMps >= 0.7 -> WALKING // ~2.5 km/h+
                else -> STILL
            }
        }
    }
}

enum class LogEventType(val label: String) {
    LOCATION_PING("Location Ping"),
    ZONE_ENTER("Zone Entered"),
    ZONE_EXIT("Zone Exited"),
    PROXIMITY_ALERT("Proximity Alert"),
    LOW_BATTERY("Low Battery");

    companion object {
        fun fromRaw(raw: String?): LogEventType {
            return enumValues<LogEventType>().firstOrNull { it.name == raw } ?: LOCATION_PING
        }
    }
}

enum class CircleMessageType(val label: String) {
    TEXT("Message"),
    CHECK_IN("Check-In"),
    SOS_PING("SOS Ping"),
    ETA_SHARE("ETA Share");

    companion object {
        fun fromRaw(raw: String?): CircleMessageType {
            return enumValues<CircleMessageType>().firstOrNull { it.name == raw } ?: TEXT
        }
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val activeCircleId: String = "",
    val sharingEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CircleInvite(
    @DocumentId val id: String = "",
    val circleId: String = "",
    val circleName: String = "",
    val ownerId: String = "",
    val inviteCode: String = "",
    val wrappedCircleKey: String = "",
    val keyFingerprint: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Circle(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val memberUids: List<String> = emptyList(),
    val keyFingerprint: String = "",
    val wrappedCircleKey: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CircleMember(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val speedMps: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val activityStatus: String = ActivityStatus.STILL.name,
    val batteryLevel: Long = 100L,
    val charging: Boolean = false,
    val sharingPaused: Boolean = false,
    val placeLabel: String = "",
    val encryptedTelemetry: String = "",
    val telemetryIv: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GeofenceZone(
    @DocumentId val id: String = "",
    val circleId: String = "",
    val creatorId: String = "",
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val radiusMeters: Double = 200.0,
    val alertOnEnter: Boolean = true,
    val alertOnExit: Boolean = true,
    val colorHex: String = "#2DD4BF",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ActivityLogDoc(
    @DocumentId val id: String = "",
    val circleId: String = "",
    val userId: String = "",
    val memberName: String = "",
    val eventType: String = LogEventType.LOCATION_PING.name,
    val activityStatus: String = ActivityStatus.STILL.name,
    val encryptedPayload: String = "",
    val iv: String = "",
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class EncryptedMessageDoc(
    @DocumentId val id: String = "",
    val circleId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val encryptedBody: String = "",
    val iv: String = "",
    val keyFingerprint: String = "",
    val messageType: String = CircleMessageType.TEXT.name,
    val memberUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null
)

// --- Decrypted / Domain Models used in UI & Local Encrypted Cache ---

@Serializable
data class TelemetryPayload(
    val latitude: Double,
    val longitude: Double,
    val speedMps: Double,
    val accuracyMeters: Double,
    val activityStatus: String,
    val batteryLevel: Int,
    val charging: Boolean,
    val sharingPaused: Boolean,
    val placeLabel: String,
    val updatedAtMillis: Long
)

@Serializable
data class ZonePayload(
    val id: String,
    val circleId: String,
    val creatorId: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double,
    val alertOnEnter: Boolean,
    val alertOnExit: Boolean,
    val colorHex: String,
    val updatedAtMillis: Long
)

@Serializable
data class ActivityLogPayload(
    val latitude: Double,
    val longitude: Double,
    val speedKmh: Double,
    val batteryLevel: Int,
    val summary: String,
    val zoneName: String = ""
)

data class DecryptedActivityLog(
    val id: String,
    val circleId: String,
    val userId: String,
    val memberName: String,
    val eventType: LogEventType,
    val activityStatus: ActivityStatus,
    val payload: ActivityLogPayload,
    val createdAtMillis: Long,
    val pendingSync: Boolean = false
)

data class DecryptedCircleMessage(
    val id: String,
    val circleId: String,
    val senderId: String,
    val senderName: String,
    val messageType: CircleMessageType,
    val body: String,
    val keyFingerprint: String,
    val createdAtMillis: Long,
    val isDecrypted: Boolean = true,
    val pendingSync: Boolean = false
)

data class LiveMemberState(
    val circleId: String,
    val userId: String,
    val displayName: String,
    val latitude: Double,
    val longitude: Double,
    val speedMps: Double,
    val accuracyMeters: Double,
    val activityStatus: ActivityStatus,
    val batteryLevel: Int,
    val charging: Boolean,
    val sharingPaused: Boolean,
    val placeLabel: String,
    val updatedAtMillis: Long,
    val pendingSync: Boolean = false
) {
    val speedKmh: Double get() = speedMps * 3.6
}
