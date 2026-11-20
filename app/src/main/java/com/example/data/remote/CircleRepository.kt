package com.example.data.remote

import android.content.Context
import com.example.R
import com.example.crypto.CryptoManager
import com.example.data.local.CachedCircleEntity
import com.example.data.local.CachedLocationLogEntity
import com.example.data.local.CachedMemberEntity
import com.example.data.local.CachedMessageEntity
import com.example.data.local.CachedZoneEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.PulseDao
import com.example.data.local.PulseDatabase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CircleRepository(
    private val db: FirebaseFirestore,
    private val dao: PulseDao,
    private val prefs: PreferencesManager,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        dao = PulseDatabase.getInstance(context).pulseDao(),
        prefs = PreferencesManager(context)
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()
    private val circleKeyCache = ConcurrentHashMap<String, String>()
    private val knownMemberDocs = ConcurrentHashMap.newKeySet<String>()
    private val lastLocalMemberPersistMs = ConcurrentHashMap<String, Long>()

    private suspend fun resolveCircleKey(circleId: String, fallbackKey: String = ""): String {
        circleKeyCache[circleId]?.takeIf { it.isNotBlank() }?.let { return it }
        val fromPrefs = prefs.getCircleKey(circleId)
        val resolved = fromPrefs?.takeIf { it.isNotBlank() } ?: fallbackKey
        if (resolved.isNotBlank()) {
            circleKeyCache[circleId] = resolved
        }
        return resolved
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val snap = docRef.get().await()
            val displayName = (user.displayName?.takeIf { it.isNotBlank() } ?: "Circle Member").take(60)
            val email = (user.email ?: "").take(120)
            val photoUrl = (user.photoUrl?.toString() ?: "").take(500)
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "sharingEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                val updates = mapOf(
                    "displayName" to displayName,
                    "email" to email,
                    "photoUrl" to photoUrl,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeCircles(userId: String): Flow<List<Circle>> = flow {
        val path = "circles"
        val remoteFlow = db.collection("circles")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                val list = snapshot.toObjects(Circle::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                // Persist circle keys & metadata locally encrypted at rest
                list.forEach { circle ->
                    if (circle.id.isNotBlank() && circle.wrappedCircleKey.isNotBlank()) {
                        circleKeyCache[circle.id] = circle.wrappedCircleKey
                        prefs.saveCircleKey(circle.id, circle.wrappedCircleKey)
                    }
                }
                dao.upsertCircles(
                    list.map { c ->
                        CachedCircleEntity(
                            id = c.id,
                            ownerId = c.ownerId,
                            name = c.name,
                            inviteCode = c.inviteCode,
                            keyFingerprint = c.keyFingerprint,
                            memberUidsCsv = c.memberUids.joinToString(","),
                            updatedAtMillis = (c.updatedAt ?: c.createdAt ?: Timestamp.now()).toDate().time
                        )
                    }
                )
                list.sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }

        emitAll(remoteFlow)
    }

    fun observeCachedCircles(): Flow<List<Circle>> =
        dao.observeCircles().map { cached ->
            cached.map { c ->
                Circle(
                    id = c.id,
                    ownerId = c.ownerId,
                    name = c.name,
                    inviteCode = c.inviteCode,
                    memberUids = c.memberUidsCsv.split(",").filter { it.isNotBlank() },
                    keyFingerprint = c.keyFingerprint
                )
            }
        }

    suspend fun createCircle(name: String): Result<Circle> {
        val cleanName = name.trim().take(50)
        require(cleanName.isNotEmpty()) { "Circle name cannot be empty" }
        val uid = requireUserId()
        val circleId = "circle_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val inviteCode = generateInviteCode()
        val rawKey = CryptoManager.generateCircleKeyBase64()
        val fingerprint = CryptoManager.computeKeyFingerprint(rawKey)
        val path = "circles/$circleId"

        return try {
            val circlePayload = mapOf(
                "ownerId" to uid,
                "name" to cleanName,
                "inviteCode" to inviteCode,
                "memberUids" to listOf(uid),
                "keyFingerprint" to fingerprint,
                "wrappedCircleKey" to rawKey,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("circles").document(circleId).set(circlePayload).await()

            val invitePayload = mapOf(
                "circleId" to circleId,
                "circleName" to cleanName,
                "ownerId" to uid,
                "inviteCode" to inviteCode,
                "wrappedCircleKey" to rawKey,
                "keyFingerprint" to fingerprint,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("circle_invites").document(inviteCode).set(invitePayload).await()

            circleKeyCache[circleId] = rawKey
            prefs.saveCircleKey(circleId, rawKey)
            prefs.setActiveCircleId(circleId)

            Result.success(
                Circle(
                    id = circleId,
                    ownerId = uid,
                    name = cleanName,
                    inviteCode = inviteCode,
                    memberUids = listOf(uid),
                    keyFingerprint = fingerprint,
                    wrappedCircleKey = rawKey
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinCircleByInviteCode(rawCode: String): Result<String> {
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        if (code.length !in 6..12) {
            return Result.failure(IllegalArgumentException("Invite code must be 6-12 characters."))
        }
        val uid = requireUserId()
        val invitePath = "circle_invites/$code"
        return try {
            val inviteSnap = db.collection("circle_invites").document(code).get().await()
            val invite = inviteSnap.toObject(CircleInvite::class.java)
                ?: return Result.failure(IllegalStateException("Invite code '$code' was not found."))

            val circleRef = db.collection("circles").document(invite.circleId)
            circleRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            if (invite.wrappedCircleKey.isNotBlank()) {
                circleKeyCache[invite.circleId] = invite.wrappedCircleKey
            }
            prefs.saveCircleKey(invite.circleId, invite.wrappedCircleKey)
            prefs.setActiveCircleId(invite.circleId)
            Result.success(invite.circleId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, invitePath)
            Result.failure(e)
        }
    }

    suspend fun syncSubcollectionMembership(circle: Circle) {
        if (circle.id.isBlank() || circle.memberUids.isEmpty()) return
        val uid = auth.currentUser?.uid ?: return
        try {
            val membersSnap = db.collection("circles").document(circle.id)
                .collection("members")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            for (doc in membersSnap.documents) {
                val existing = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                if (existing.toSet() != circle.memberUids.toSet()) {
                    doc.reference.update("memberUids", circle.memberUids).await()
                }
            }
            val zonesSnap = db.collection("circles").document(circle.id)
                .collection("zones")
                .whereArrayContains("memberUids", uid)
                .get()
                .await()
            for (doc in zonesSnap.documents) {
                val existing = (doc.get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                if (existing.toSet() != circle.memberUids.toSet()) {
                    doc.reference.update("memberUids", circle.memberUids).await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "circles/${circle.id}")
        }
    }

    fun observeMembers(circleId: String, userId: String): Flow<List<LiveMemberState>> {
        val path = "circles/$circleId/members"
        val remoteFlow = db.collection("circles").document(circleId)
            .collection("members")
            .whereArrayContains("memberUids", userId)
            .snapshots(MetadataChanges.INCLUDE)
            .map { snapshot ->
                val docs = snapshot.toObjects(CircleMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val circleKey = resolveCircleKey(circleId)
                val states = docs.map { doc ->
                    knownMemberDocs.add("$circleId:${doc.userId}")
                    val decryptedPayload = if (circleKey.isNotBlank() && doc.encryptedTelemetry.isNotBlank() && doc.telemetryIv.isNotBlank()) {
                        CryptoManager.decryptWithCircleKey(doc.encryptedTelemetry, doc.telemetryIv, circleKey)
                            ?.let { runCatching { json.decodeFromString<TelemetryPayload>(it) }.getOrNull() }
                    } else null

                    val updatedMillis = (doc.updatedAt ?: doc.createdAt ?: Timestamp.now()).toDate().time
                    LiveMemberState(
                        circleId = circleId,
                        userId = doc.userId,
                        displayName = doc.displayName,
                        latitude = decryptedPayload?.latitude ?: doc.latitude,
                        longitude = decryptedPayload?.longitude ?: doc.longitude,
                        speedMps = decryptedPayload?.speedMps ?: doc.speedMps,
                        accuracyMeters = decryptedPayload?.accuracyMeters ?: doc.accuracyMeters,
                        activityStatus = ActivityStatus.fromRaw(decryptedPayload?.activityStatus ?: doc.activityStatus),
                        batteryLevel = decryptedPayload?.batteryLevel ?: doc.batteryLevel.toInt().coerceIn(0, 100),
                        charging = decryptedPayload?.charging ?: doc.charging,
                        sharingPaused = decryptedPayload?.sharingPaused ?: doc.sharingPaused,
                        placeLabel = decryptedPayload?.placeLabel ?: doc.placeLabel,
                        updatedAtMillis = decryptedPayload?.updatedAtMillis ?: updatedMillis
                    )
                }
                if (!snapshot.metadata.hasPendingWrites()) {
                    cacheMembersLocally(circleId, states, pendingSync = false)
                }
                states
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }

        return remoteFlow
    }

    fun observeCachedMembers(circleId: String): Flow<List<LiveMemberState>> =
        dao.observeMembers(circleId).map { entities ->
            entities.mapNotNull { entity ->
                val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: return@mapNotNull null
                val payload = runCatching { json.decodeFromString<TelemetryPayload>(plain) }.getOrNull() ?: return@mapNotNull null
                LiveMemberState(
                    circleId = entity.circleId,
                    userId = entity.userId,
                    displayName = entity.displayName,
                    latitude = payload.latitude,
                    longitude = payload.longitude,
                    speedMps = payload.speedMps,
                    accuracyMeters = payload.accuracyMeters,
                    activityStatus = ActivityStatus.fromRaw(payload.activityStatus),
                    batteryLevel = payload.batteryLevel,
                    charging = payload.charging,
                    sharingPaused = payload.sharingPaused,
                    placeLabel = payload.placeLabel,
                    updatedAtMillis = payload.updatedAtMillis,
                    pendingSync = entity.pendingSync
                )
            }
        }

    suspend fun publishMemberTelemetry(
        circle: Circle,
        displayName: String,
        latitude: Double,
        longitude: Double,
        speedMps: Double,
        accuracyMeters: Double,
        activityStatus: ActivityStatus,
        batteryLevel: Int,
        charging: Boolean,
        sharingPaused: Boolean,
        placeLabel: String,
        isOnline: Boolean
    ): Result<Unit> {
        val uid = requireUserId()
        val safeName = displayName.trim().ifBlank { "Member" }.take(60)
        val safePlace = placeLabel.trim().take(80)
        val now = System.currentTimeMillis()
        val payloadObj = TelemetryPayload(
            latitude = latitude.coerceIn(-90.0, 90.0),
            longitude = longitude.coerceIn(-180.0, 180.0),
            speedMps = speedMps.coerceIn(0.0, 200.0),
            accuracyMeters = accuracyMeters.coerceIn(0.0, 5000.0),
            activityStatus = activityStatus.name,
            batteryLevel = batteryLevel.coerceIn(0, 100),
            charging = charging,
            sharingPaused = sharingPaused,
            placeLabel = safePlace,
            updatedAtMillis = now
        )
        val payloadJson = json.encodeToString(payloadObj)
        val compositeId = "${circle.id}:$uid"

        if (!isOnline) {
            val (localCt, localIv) = CryptoManager.encryptLocalAtRest(payloadJson)
            dao.upsertMember(
                CachedMemberEntity(
                    compositeId = compositeId,
                    circleId = circle.id,
                    userId = uid,
                    displayName = safeName,
                    encryptedBlob = localCt,
                    localIv = localIv,
                    updatedAtMillis = now,
                    pendingSync = true
                )
            )
            lastLocalMemberPersistMs[compositeId] = now
            return Result.success(Unit)
        }

        val circleKey = resolveCircleKey(circle.id, circle.wrappedCircleKey)
        val envelope = if (circleKey.isNotBlank()) {
            CryptoManager.encryptWithCircleKey(payloadJson, circleKey)
        } else null

        val path = "circles/${circle.id}/members/$uid"
        return try {
            val docRef = db.collection("circles").document(circle.id)
                .collection("members").document(uid)
            val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid
            val updateMap = mapOf(
                "displayName" to safeName,
                "latitude" to payloadObj.latitude,
                "longitude" to payloadObj.longitude,
                "speedMps" to payloadObj.speedMps,
                "accuracyMeters" to payloadObj.accuracyMeters,
                "activityStatus" to activityStatus.name,
                "batteryLevel" to payloadObj.batteryLevel.toLong(),
                "charging" to charging,
                "sharingPaused" to sharingPaused,
                "placeLabel" to safePlace,
                "encryptedTelemetry" to (envelope?.ciphertextBase64 ?: ""),
                "telemetryIv" to (envelope?.ivBase64 ?: ""),
                "memberUids" to memberUids,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (knownMemberDocs.contains(compositeId)) {
                try {
                    docRef.update(updateMap).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                        knownMemberDocs.remove(compositeId)
                        val createMap = updateMap + mapOf(
                            "userId" to uid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        docRef.set(createMap).await()
                        knownMemberDocs.add(compositeId)
                    } else {
                        throw e
                    }
                }
            } else {
                try {
                    docRef.update(updateMap).await()
                    knownMemberDocs.add(compositeId)
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.NOT_FOUND) {
                        val createMap = updateMap + mapOf(
                            "userId" to uid,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                        docRef.set(createMap).await()
                        knownMemberDocs.add(compositeId)
                    } else {
                        throw e
                    }
                }
            }

            // Throttle Room local disk persistence to every 2.5s while online so 1Hz Firestore sync has minimal overhead
            val lastDiskWrite = lastLocalMemberPersistMs[compositeId] ?: 0L
            if (now - lastDiskWrite >= 2500L) {
                lastLocalMemberPersistMs[compositeId] = now
                val (localCt, localIv) = CryptoManager.encryptLocalAtRest(payloadJson)
                dao.upsertMember(
                    CachedMemberEntity(
                        compositeId = compositeId,
                        circleId = circle.id,
                        userId = uid,
                        displayName = safeName,
                        encryptedBlob = localCt,
                        localIv = localIv,
                        updatedAtMillis = now,
                        pendingSync = false
                    )
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val (localCt, localIv) = CryptoManager.encryptLocalAtRest(payloadJson)
            dao.upsertMember(
                CachedMemberEntity(
                    compositeId = compositeId,
                    circleId = circle.id,
                    userId = uid,
                    displayName = safeName,
                    encryptedBlob = localCt,
                    localIv = localIv,
                    updatedAtMillis = now,
                    pendingSync = true
                )
            )
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeZones(circleId: String, userId: String): Flow<List<ZonePayload>> = flow {
        val path = "circles/$circleId/zones"
        val remoteFlow = db.collection("circles").document(circleId)
            .collection("zones")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                val docs = snapshot.toObjects(GeofenceZone::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val zones = docs.map { z ->
                    ZonePayload(
                        id = z.id,
                        circleId = z.circleId,
                        creatorId = z.creatorId,
                        name = z.name,
                        latitude = z.latitude,
                        longitude = z.longitude,
                        radiusMeters = z.radiusMeters,
                        alertOnEnter = z.alertOnEnter,
                        alertOnExit = z.alertOnExit,
                        colorHex = z.colorHex,
                        updatedAtMillis = (z.updatedAt ?: z.createdAt ?: Timestamp.now()).toDate().time
                    )
                }
                cacheZonesLocally(zones)
                zones
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }
        emitAll(remoteFlow)
    }

    fun observeCachedZones(circleId: String): Flow<List<ZonePayload>> =
        dao.observeZones(circleId).map { entities ->
            entities.mapNotNull { entity ->
                val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: return@mapNotNull null
                runCatching { json.decodeFromString<ZonePayload>(plain) }.getOrNull()
            }
        }

    suspend fun createGeofenceZone(
        circle: Circle,
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        alertOnEnter: Boolean,
        alertOnExit: Boolean,
        colorHex: String
    ): Result<Unit> {
        val uid = requireUserId()
        val cleanName = name.trim().take(50)
        require(cleanName.isNotEmpty()) { "Zone name is required" }
        val zoneId = "zone_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val safeRadius = radiusMeters.coerceIn(50.0, 5000.0)
        val safeLat = latitude.coerceIn(-90.0, 90.0)
        val safeLng = longitude.coerceIn(-180.0, 180.0)
        val safeColor = colorHex.take(9).ifBlank { "#2DD4BF" }
        val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid

        val zoneObj = ZonePayload(
            id = zoneId,
            circleId = circle.id,
            creatorId = uid,
            name = cleanName,
            latitude = safeLat,
            longitude = safeLng,
            radiusMeters = safeRadius,
            alertOnEnter = alertOnEnter,
            alertOnExit = alertOnExit,
            colorHex = safeColor,
            updatedAtMillis = System.currentTimeMillis()
        )
        val (localCt, localIv) = CryptoManager.encryptLocalAtRest(json.encodeToString(zoneObj))
        dao.upsertZone(
            CachedZoneEntity(
                id = zoneId,
                circleId = circle.id,
                creatorId = uid,
                encryptedBlob = localCt,
                localIv = localIv,
                updatedAtMillis = zoneObj.updatedAtMillis,
                pendingSync = false
            )
        )

        val path = "circles/${circle.id}/zones/$zoneId"
        return try {
            val payload = mapOf(
                "circleId" to circle.id,
                "creatorId" to uid,
                "name" to cleanName,
                "latitude" to safeLat,
                "longitude" to safeLng,
                "radiusMeters" to safeRadius,
                "alertOnEnter" to alertOnEnter,
                "alertOnExit" to alertOnExit,
                "colorHex" to safeColor,
                "memberUids" to memberUids,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("circles").document(circle.id)
                .collection("zones").document(zoneId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteGeofenceZone(circleId: String, zoneId: String): Result<Unit> {
        dao.deleteZone(zoneId)
        val path = "circles/$circleId/zones/$zoneId"
        return try {
            db.collection("circles").document(circleId)
                .collection("zones").document(zoneId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeActivityLogs(circleId: String, userId: String): Flow<List<DecryptedActivityLog>> = flow {
        val path = "circles/$circleId/activity_logs"
        val remoteFlow = db.collection("circles").document(circleId)
            .collection("activity_logs")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                val docs = snapshot.toObjects(ActivityLogDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val circleKey = prefs.getCircleKey(circleId)
                val decrypted = docs.mapNotNull { doc ->
                    val plainJson = if (!circleKey.isNullOrBlank()) {
                        CryptoManager.decryptWithCircleKey(doc.encryptedPayload, doc.iv, circleKey)
                    } else null
                    val payload = plainJson?.let {
                        runCatching { json.decodeFromString<ActivityLogPayload>(it) }.getOrNull()
                    } ?: ActivityLogPayload(0.0, 0.0, 0.0, 100, "Encrypted location record")
                    val createdMillis = (doc.createdAt ?: Timestamp.now()).toDate().time
                    DecryptedActivityLog(
                        id = doc.id,
                        circleId = doc.circleId,
                        userId = doc.userId,
                        memberName = doc.memberName,
                        eventType = LogEventType.fromRaw(doc.eventType),
                        activityStatus = ActivityStatus.fromRaw(doc.activityStatus),
                        payload = payload,
                        createdAtMillis = createdMillis
                    )
                }
                cacheLogsLocally(decrypted, docs)
                decrypted.sortedByDescending { it.createdAtMillis }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }
        emitAll(remoteFlow)
    }

    fun observeCachedActivityLogs(circleId: String): Flow<List<DecryptedActivityLog>> =
        dao.observeActivityLogs(circleId).map { entities ->
            entities.mapNotNull { entity ->
                val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: return@mapNotNull null
                val parts = plain.split("|", limit = 2)
                val memberName = parts.getOrNull(0) ?: "Member"
                val payloadJson = parts.getOrNull(1) ?: return@mapNotNull null
                val payload = runCatching { json.decodeFromString<ActivityLogPayload>(payloadJson) }.getOrNull() ?: return@mapNotNull null
                DecryptedActivityLog(
                    id = entity.id,
                    circleId = entity.circleId,
                    userId = entity.userId,
                    memberName = memberName,
                    eventType = LogEventType.fromRaw(entity.eventType),
                    activityStatus = ActivityStatus.fromRaw(entity.activityStatus),
                    payload = payload,
                    createdAtMillis = entity.createdAtMillis,
                    pendingSync = entity.pendingSync
                )
            }
        }

    suspend fun recordActivityLog(
        circle: Circle,
        memberName: String,
        eventType: LogEventType,
        activityStatus: ActivityStatus,
        payload: ActivityLogPayload,
        isOnline: Boolean
    ): Result<Unit> {
        val uid = requireUserId()
        val logId = "log_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val circleKey = prefs.getCircleKey(circle.id) ?: circle.wrappedCircleKey
        if (circleKey.isBlank()) return Result.failure(IllegalStateException("Missing E2EE circle key"))

        val payloadJson = json.encodeToString(payload)
        val envelope = CryptoManager.encryptWithCircleKey(payloadJson, circleKey)
        val safeName = memberName.trim().ifBlank { "Member" }.take(60)
        val (localCt, localIv) = CryptoManager.encryptLocalAtRest("$safeName|$payloadJson")
        val now = System.currentTimeMillis()

        dao.upsertActivityLog(
            CachedLocationLogEntity(
                id = logId,
                circleId = circle.id,
                userId = uid,
                eventType = eventType.name,
                activityStatus = activityStatus.name,
                encryptedBlob = localCt,
                localIv = localIv,
                circleCiphertext = envelope.ciphertextBase64,
                circleIv = envelope.ivBase64,
                createdAtMillis = now,
                pendingSync = !isOnline
            )
        )

        if (!isOnline) return Result.success(Unit)

        val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid
        val path = "circles/${circle.id}/activity_logs/$logId"
        return try {
            val docPayload = mapOf(
                "circleId" to circle.id,
                "userId" to uid,
                "memberName" to safeName,
                "eventType" to eventType.name,
                "activityStatus" to activityStatus.name,
                "encryptedPayload" to envelope.ciphertextBase64,
                "iv" to envelope.ivBase64,
                "memberUids" to memberUids,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("circles").document(circle.id)
                .collection("activity_logs").document(logId)
                .set(docPayload)
                .await()
            dao.markLogSynced(logId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    fun observeMessages(circleId: String, userId: String): Flow<List<DecryptedCircleMessage>> = flow {
        val path = "circles/$circleId/messages"
        val remoteFlow = db.collection("circles").document(circleId)
            .collection("messages")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                val docs = snapshot.toObjects(EncryptedMessageDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                val circleKey = prefs.getCircleKey(circleId)
                val decrypted = docs.map { doc ->
                    val plain = if (!circleKey.isNullOrBlank()) {
                        CryptoManager.decryptWithCircleKey(doc.encryptedBody, doc.iv, circleKey)
                    } else null
                    val createdMillis = (doc.createdAt ?: Timestamp.now()).toDate().time
                    DecryptedCircleMessage(
                        id = doc.id,
                        circleId = doc.circleId,
                        senderId = doc.senderId,
                        senderName = doc.senderName,
                        messageType = CircleMessageType.fromRaw(doc.messageType),
                        body = plain ?: "[Encrypted message • key mismatch]",
                        keyFingerprint = doc.keyFingerprint,
                        createdAtMillis = createdMillis,
                        isDecrypted = plain != null
                    )
                }
                cacheMessagesLocally(decrypted, docs)
                decrypted.sortedBy { it.createdAtMillis }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(firestoreError ?: error, OperationType.LIST, path)
                }
                throw error
            }
        emitAll(remoteFlow)
    }

    fun observeCachedMessages(circleId: String): Flow<List<DecryptedCircleMessage>> =
        dao.observeMessages(circleId).map { entities ->
            entities.mapNotNull { entity ->
                val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: return@mapNotNull null
                DecryptedCircleMessage(
                    id = entity.id,
                    circleId = entity.circleId,
                    senderId = entity.senderId,
                    senderName = entity.senderName,
                    messageType = CircleMessageType.fromRaw(entity.messageType),
                    body = plain,
                    keyFingerprint = entity.keyFingerprint,
                    createdAtMillis = entity.createdAtMillis,
                    isDecrypted = true,
                    pendingSync = entity.pendingSync
                )
            }
        }

    suspend fun sendEncryptedMessage(
        circle: Circle,
        senderName: String,
        plaintextBody: String,
        messageType: CircleMessageType,
        isOnline: Boolean
    ): Result<Unit> {
        val uid = requireUserId()
        val cleanBody = plaintextBody.trim().take(500)
        if (cleanBody.isEmpty()) return Result.failure(IllegalArgumentException("Message cannot be empty"))
        val circleKey = prefs.getCircleKey(circle.id) ?: circle.wrappedCircleKey
        if (circleKey.isBlank()) return Result.failure(IllegalStateException("Missing E2EE circle key"))

        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val envelope = CryptoManager.encryptWithCircleKey(cleanBody, circleKey)
        val safeName = senderName.trim().ifBlank { "Member" }.take(60)
        val (localCt, localIv) = CryptoManager.encryptLocalAtRest(cleanBody)
        val now = System.currentTimeMillis()

        dao.upsertMessage(
            CachedMessageEntity(
                id = msgId,
                circleId = circle.id,
                senderId = uid,
                senderName = safeName,
                messageType = messageType.name,
                encryptedBlob = localCt,
                localIv = localIv,
                circleCiphertext = envelope.ciphertextBase64,
                circleIv = envelope.ivBase64,
                keyFingerprint = envelope.keyFingerprint,
                createdAtMillis = now,
                pendingSync = !isOnline
            )
        )

        if (!isOnline) return Result.success(Unit)

        val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid
        val path = "circles/${circle.id}/messages/$msgId"
        return try {
            val payload = mapOf(
                "circleId" to circle.id,
                "senderId" to uid,
                "senderName" to safeName,
                "encryptedBody" to envelope.ciphertextBase64,
                "iv" to envelope.ivBase64,
                "keyFingerprint" to envelope.keyFingerprint,
                "messageType" to messageType.name,
                "memberUids" to memberUids,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("circles").document(circle.id)
                .collection("messages").document(msgId)
                .set(payload)
                .await()
            dao.markMessageSynced(msgId)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun flushPendingOfflineQueue(circles: List<Circle>) {
        val uid = auth.currentUser?.uid ?: return
        val circleMap = circles.associateBy { it.id }

        // 1. Flush pending member telemetry
        val pendingMembers = dao.getPendingMembers()
        for (entity in pendingMembers) {
            val circle = circleMap[entity.circleId] ?: continue
            val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: continue
            val payload = runCatching { json.decodeFromString<TelemetryPayload>(plain) }.getOrNull() ?: continue
            publishMemberTelemetry(
                circle = circle,
                displayName = entity.displayName,
                latitude = payload.latitude,
                longitude = payload.longitude,
                speedMps = payload.speedMps,
                accuracyMeters = payload.accuracyMeters,
                activityStatus = ActivityStatus.fromRaw(payload.activityStatus),
                batteryLevel = payload.batteryLevel,
                charging = payload.charging,
                sharingPaused = payload.sharingPaused,
                placeLabel = payload.placeLabel,
                isOnline = true
            )
        }

        // 2. Flush pending activity logs
        val pendingLogs = dao.getPendingLogs()
        for (entity in pendingLogs) {
            val circle = circleMap[entity.circleId] ?: continue
            val plain = CryptoManager.decryptLocalAtRest(entity.encryptedBlob, entity.localIv) ?: continue
            val memberName = plain.substringBefore("|").ifBlank { "Member" }.take(60)
            val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid
            try {
                db.collection("circles").document(circle.id)
                    .collection("activity_logs").document(entity.id)
                    .set(
                        mapOf(
                            "circleId" to circle.id,
                            "userId" to uid,
                            "memberName" to memberName,
                            "eventType" to entity.eventType,
                            "activityStatus" to entity.activityStatus,
                            "encryptedPayload" to entity.circleCiphertext,
                            "iv" to entity.circleIv,
                            "memberUids" to memberUids,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
                dao.markLogSynced(entity.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, "circles/${circle.id}/activity_logs/${entity.id}")
            }
        }

        // 3. Flush pending E2EE messages
        val pendingMessages = dao.getPendingMessages()
        for (entity in pendingMessages) {
            val circle = circleMap[entity.circleId] ?: continue
            val memberUids = if (circle.memberUids.contains(uid)) circle.memberUids else circle.memberUids + uid
            try {
                db.collection("circles").document(circle.id)
                    .collection("messages").document(entity.id)
                    .set(
                        mapOf(
                            "circleId" to circle.id,
                            "senderId" to uid,
                            "senderName" to entity.senderName,
                            "encryptedBody" to entity.circleCiphertext,
                            "iv" to entity.circleIv,
                            "keyFingerprint" to entity.keyFingerprint,
                            "messageType" to entity.messageType,
                            "memberUids" to memberUids,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
                dao.markMessageSynced(entity.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.CREATE, "circles/${circle.id}/messages/${entity.id}")
            }
        }
    }

    fun observePendingSyncCount(): Flow<Int> = dao.observePendingSyncCount()

    private suspend fun cacheMembersLocally(circleId: String, members: List<LiveMemberState>, pendingSync: Boolean) {
        val entities = members.map { m ->
            val payload = TelemetryPayload(
                latitude = m.latitude,
                longitude = m.longitude,
                speedMps = m.speedMps,
                accuracyMeters = m.accuracyMeters,
                activityStatus = m.activityStatus.name,
                batteryLevel = m.batteryLevel,
                charging = m.charging,
                sharingPaused = m.sharingPaused,
                placeLabel = m.placeLabel,
                updatedAtMillis = m.updatedAtMillis
            )
            val (ct, iv) = CryptoManager.encryptLocalAtRest(json.encodeToString(payload))
            CachedMemberEntity(
                compositeId = "$circleId:${m.userId}",
                circleId = circleId,
                userId = m.userId,
                displayName = m.displayName,
                encryptedBlob = ct,
                localIv = iv,
                updatedAtMillis = m.updatedAtMillis,
                pendingSync = pendingSync
            )
        }
        dao.upsertMembers(entities)
    }

    private suspend fun cacheZonesLocally(zones: List<ZonePayload>) {
        val entities = zones.map { z ->
            val (ct, iv) = CryptoManager.encryptLocalAtRest(json.encodeToString(z))
            CachedZoneEntity(
                id = z.id,
                circleId = z.circleId,
                creatorId = z.creatorId,
                encryptedBlob = ct,
                localIv = iv,
                updatedAtMillis = z.updatedAtMillis,
                pendingSync = false
            )
        }
        dao.upsertZones(entities)
    }

    private suspend fun cacheLogsLocally(logs: List<DecryptedActivityLog>, docs: List<ActivityLogDoc>) {
        val docMap = docs.associateBy { it.id }
        val entities = logs.map { log ->
            val raw = docMap[log.id]
            val payloadJson = json.encodeToString(log.payload)
            val (ct, iv) = CryptoManager.encryptLocalAtRest("${log.memberName}|$payloadJson")
            CachedLocationLogEntity(
                id = log.id,
                circleId = log.circleId,
                userId = log.userId,
                eventType = log.eventType.name,
                activityStatus = log.activityStatus.name,
                encryptedBlob = ct,
                localIv = iv,
                circleCiphertext = raw?.encryptedPayload ?: "",
                circleIv = raw?.iv ?: "",
                createdAtMillis = log.createdAtMillis,
                pendingSync = false
            )
        }
        dao.upsertActivityLogs(entities)
    }

    private suspend fun cacheMessagesLocally(messages: List<DecryptedCircleMessage>, docs: List<EncryptedMessageDoc>) {
        val docMap = docs.associateBy { it.id }
        val entities = messages.filter { it.isDecrypted }.map { msg ->
            val raw = docMap[msg.id]
            val (ct, iv) = CryptoManager.encryptLocalAtRest(msg.body)
            CachedMessageEntity(
                id = msg.id,
                circleId = msg.circleId,
                senderId = msg.senderId,
                senderName = msg.senderName,
                messageType = msg.messageType.name,
                encryptedBlob = ct,
                localIv = iv,
                circleCiphertext = raw?.encryptedBody ?: "",
                circleIv = raw?.iv ?: "",
                keyFingerprint = msg.keyFingerprint,
                createdAtMillis = msg.createdAtMillis,
                pendingSync = false
            )
        }
        dao.upsertMessages(entities)
    }

    private fun generateInviteCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars[random.nextInt(chars.length)] }.joinToString("")
    }
}
