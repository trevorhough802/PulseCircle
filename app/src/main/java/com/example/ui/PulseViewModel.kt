package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.crypto.CryptoManager
import com.example.data.local.PreferencesManager
import com.example.data.local.ThemeMode
import com.example.data.local.UserPreferences
import com.example.data.remote.ActivityLogPayload
import com.example.data.remote.ActivityStatus
import com.example.data.remote.Circle
import com.example.data.remote.CircleMessageType
import com.example.data.remote.CircleRepository
import com.example.data.remote.DecryptedActivityLog
import com.example.data.remote.DecryptedCircleMessage
import com.example.data.remote.LiveMemberState
import com.example.data.remote.LogEventType
import com.example.data.remote.ZonePayload
import com.example.location.ConnectivityMonitor
import com.example.location.DeviceTelemetry
import com.example.location.GeofenceAndProximityEngine
import com.example.location.LiveAlertEvent
import com.example.location.LiveTelemetryCoordinator
import com.example.location.LocationAndTelemetryManager
import com.example.ui.map.OfflineStateMapManager
import com.example.ui.map.StateMapDownloadProgress
import com.example.ui.map.StateRegion
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@OptIn(ExperimentalCoroutinesApi::class)
class PulseViewModel(
    private val repository: CircleRepository,
    private val prefs: PreferencesManager,
    private val locationManager: LocationAndTelemetryManager,
    private val connectivityMonitor: ConnectivityMonitor,
    private val geofenceEngine: GeofenceAndProximityEngine,
    private val telemetryCoordinator: LiveTelemetryCoordinator,
    private val offlineStateMapManager: OfflineStateMapManager,
    private val currentUser: FirebaseUser
) : ViewModel() {

    val currentUserId: String = currentUser.uid
    val currentUserName: String = currentUser.displayName?.takeIf { it.isNotBlank() } ?: "Me"

    val isOnline: StateFlow<Boolean> = connectivityMonitor.isOnline
    val preferences: StateFlow<UserPreferences> = prefs.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UserPreferences())

    val pendingSyncCount: StateFlow<Int> = repository.observePendingSyncCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val sharingPaused: StateFlow<Boolean> = telemetryCoordinator.sharingPaused

    private val _isBiometricLocked = MutableStateFlow(false)
    val isBiometricLocked: StateFlow<Boolean> = _isBiometricLocked.asStateFlow()

    val latestTelemetry: StateFlow<DeviceTelemetry?> = telemetryCoordinator.latestTelemetry
    val lastCloudSyncLatencyMs: StateFlow<Long?> = telemetryCoordinator.lastCloudSyncLatencyMs
    val isForegroundServiceActive: StateFlow<Boolean> = telemetryCoordinator.isServiceActive
    val offlineMapProgress: StateFlow<StateMapDownloadProgress?> = offlineStateMapManager.syncProgress
    val currentDetectedState: StateFlow<StateRegion?> = offlineStateMapManager.currentDetectedState

    private val _selectedMemberForTrail = MutableStateFlow<String?>(null)
    val selectedMemberForTrail: StateFlow<String?> = _selectedMemberForTrail.asStateFlow()

    private val _recentAlerts = MutableStateFlow<List<LiveAlertEvent>>(emptyList())
    val recentAlerts: StateFlow<List<LiveAlertEvent>> = _recentAlerts.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _activeCircleKeyFingerprint = MutableStateFlow("")
    val activeCircleKeyFingerprint: StateFlow<String> = _activeCircleKeyFingerprint.asStateFlow()

    private val _activeCircleRawKey = MutableStateFlow("")
    val activeCircleRawKey: StateFlow<String> = _activeCircleRawKey.asStateFlow()

    private var telemetryJob: Job? = null

    // Circles stream combining Firestore live updates with local encrypted Room fallback when offline
    val circlesState: StateFlow<UiState<List<Circle>>> =
        combine(
            repository.observeCircles(currentUserId)
                .map<List<Circle>, UiState<List<Circle>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error((firestoreError ?: error).message ?: "Unable to sync circles"))
                },
            repository.observeCachedCircles(),
            isOnline
        ) { remoteState, cachedCircles, online ->
            if (!online && cachedCircles.isNotEmpty()) {
                UiState.Success(cachedCircles)
            } else if (remoteState is UiState.Error && cachedCircles.isNotEmpty()) {
                UiState.Success(cachedCircles)
            } else {
                remoteState
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val activeCircle: StateFlow<Circle?> = combine(circlesState, preferences) { state, pref ->
        val circles = (state as? UiState.Success)?.data.orEmpty()
        circles.firstOrNull { it.id == pref.activeCircleId } ?: circles.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    private val rawMembersState: StateFlow<List<LiveMemberState>> = activeCircle
        .flatMapLatest { circle ->
            if (circle == null) {
                flowOf(emptyList())
            } else {
                combine(
                    repository.observeMembers(circle.id, currentUserId).catch { emit(emptyList()) },
                    repository.observeCachedMembers(circle.id),
                    isOnline
                ) { remote, cached, online ->
                    if (!online || remote.isEmpty()) cached else remote
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    // Overlay instant local GPS fix onto self member pin so the user sees 0ms real-time movement
    val membersState: StateFlow<List<LiveMemberState>> = combine(
        rawMembersState,
        latestTelemetry,
        activeCircle,
        sharingPaused,
        isOnline
    ) { members, localFix, circle, paused, online ->
        if (localFix == null || circle == null) {
            members
        } else {
            val existingSelf = members.firstOrNull { it.userId == currentUserId }
            val selfUpdatedAt = existingSelf?.updatedAtMillis ?: 0L
            if (localFix.timestampMillis >= selfUpdatedAt) {
                val placeLabel = existingSelf?.placeLabel?.takeIf { it.isNotBlank() } ?: when (localFix.activityStatus) {
                    ActivityStatus.DRIVING -> "On the road • ${(localFix.speedMps * 3.6).roundToInt()} km/h"
                    ActivityStatus.WALKING -> "Walking"
                    ActivityStatus.STILL -> "Stationary"
                }
                val liveSelf = LiveMemberState(
                    circleId = circle.id,
                    userId = currentUserId,
                    displayName = currentUserName,
                    latitude = localFix.latitude,
                    longitude = localFix.longitude,
                    speedMps = localFix.speedMps,
                    accuracyMeters = localFix.accuracyMeters,
                    activityStatus = localFix.activityStatus,
                    batteryLevel = localFix.batteryLevel,
                    charging = localFix.isCharging,
                    sharingPaused = paused,
                    placeLabel = placeLabel,
                    updatedAtMillis = localFix.timestampMillis,
                    pendingSync = !online
                )
                if (existingSelf != null) {
                    members.map { if (it.userId == currentUserId) liveSelf else it }
                } else {
                    listOf(liveSelf) + members
                }
            } else {
                members
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val zonesState: StateFlow<List<ZonePayload>> = activeCircle
        .flatMapLatest { circle ->
            if (circle == null) {
                flowOf(emptyList())
            } else {
                combine(
                    repository.observeZones(circle.id, currentUserId).catch { emit(emptyList()) },
                    repository.observeCachedZones(circle.id),
                    isOnline
                ) { remote, cached, online ->
                    if (!online || remote.isEmpty()) cached else remote
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activityLogsState: StateFlow<List<DecryptedActivityLog>> = activeCircle
        .flatMapLatest { circle ->
            if (circle == null) {
                flowOf(emptyList())
            } else {
                combine(
                    repository.observeActivityLogs(circle.id, currentUserId).catch { emit(emptyList()) },
                    repository.observeCachedActivityLogs(circle.id),
                    isOnline
                ) { remote, cached, online ->
                    if (!online || remote.isEmpty()) cached else remote
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val messagesState: StateFlow<List<DecryptedCircleMessage>> = activeCircle
        .flatMapLatest { circle ->
            if (circle == null) {
                flowOf(emptyList())
            } else {
                combine(
                    repository.observeMessages(circle.id, currentUserId).catch { emit(emptyList()) },
                    repository.observeCachedMessages(circle.id),
                    isOnline
                ) { remote, cached, online ->
                    if (!online || remote.isEmpty()) cached else remote
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        viewModelScope.launch {
            repository.ensureUserProfile(currentUser)
        }
        // Check initial biometric lock preference once on startup
        viewModelScope.launch {
            preferences.map { it.biometricLockEnabled }.distinctUntilChanged().collect { enabled ->
                if (enabled && !_isBiometricLocked.value) {
                    // Only lock automatically if toggled on or on cold start check below
                }
            }
        }
        viewModelScope.launch {
            val initialLock = preferences.value.biometricLockEnabled
            if (initialLock) _isBiometricLocked.value = true
        }
        // Sync circle keys & subcollection membership whenever activeCircle changes
        viewModelScope.launch {
            activeCircle.collect { circle ->
                if (circle != null) {
                    _activeCircleKeyFingerprint.value = circle.keyFingerprint
                    _activeCircleRawKey.value = prefs.getCircleKey(circle.id) ?: circle.wrappedCircleKey
                    if (isOnline.value) {
                        repository.syncSubcollectionMembership(circle)
                    }
                } else {
                    _activeCircleKeyFingerprint.value = ""
                    _activeCircleRawKey.value = ""
                }
            }
        }
        // Keep LiveTelemetryCoordinator synced with active circle, zones, and connectivity
        viewModelScope.launch {
            combine(activeCircle, zonesState, isOnline) { circle, zones, online ->
                Triple(circle, zones, online)
            }.collect { (circle, zones, online) ->
                telemetryCoordinator.updateSessionContext(
                    circle = circle,
                    zones = zones,
                    isOnline = online,
                    userName = currentUserName
                )
            }
        }
        // Automatically detect current state and download entire current + home state offline maps
        viewModelScope.launch {
            combine(latestTelemetry, isOnline, preferences) { fix, online, pref ->
                Triple(fix, online, pref.offlineAutoCache)
            }.collect { (fix, online, autoCache) ->
                if (fix != null) {
                    offlineStateMapManager.onLocationUpdated(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        isOnline = online,
                        autoCacheEnabled = autoCache
                    )
                }
            }
        }
        viewModelScope.launch {
            offlineStateMapManager.statusMessage.collect { msg ->
                if (msg != null) {
                    _statusBanner.value = msg
                    offlineStateMapManager.clearStatusMessage()
                }
            }
        }
        // Flush pending offline encrypted queue whenever connectivity returns
        viewModelScope.launch {
            isOnline.collect { online ->
                if (online) {
                    val circles = (circlesState.value as? UiState.Success)?.data.orEmpty()
                    if (circles.isNotEmpty()) {
                        repository.flushPendingOfflineQueue(circles)
                    }
                }
            }
        }
        // Evaluate geofence zones, proximity alerts, and low battery alerts continuously
        viewModelScope.launch {
            combine(membersState, zonesState, preferences) { members, zones, pref ->
                Triple(members, zones, pref.proximityAlertMeters)
            }.collect { (members, zones, proxRadius) ->
                if (members.isNotEmpty()) {
                    val newAlerts = geofenceEngine.evaluate(currentUserId, members, zones, proxRadius)
                    if (newAlerts.isNotEmpty()) {
                        _recentAlerts.value = (newAlerts + _recentAlerts.value).take(25)
                        val circle = activeCircle.value
                        val self = members.firstOrNull { it.userId == currentUserId }
                        if (circle != null) {
                            for (alert in newAlerts) {
                                if (alert.memberUid == currentUserId || alert.eventType == LogEventType.PROXIMITY_ALERT) {
                                    repository.recordActivityLog(
                                        circle = circle,
                                        memberName = alert.memberName,
                                        eventType = alert.eventType,
                                        activityStatus = self?.activityStatus ?: ActivityStatus.STILL,
                                        payload = ActivityLogPayload(
                                            latitude = self?.latitude ?: 0.0,
                                            longitude = self?.longitude ?: 0.0,
                                            speedKmh = self?.speedKmh ?: 0.0,
                                            batteryLevel = self?.batteryLevel ?: 100,
                                            summary = alert.title,
                                            zoneName = alert.zoneName
                                        ),
                                        isOnline = isOnline.value
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun startLocationTrackingIfPermitted() {
        if (!locationManager.hasLocationPermission()) return
        if (telemetryJob?.isActive == true) return
        telemetryJob = viewModelScope.launch {
            preferences
                .map { it.highFrequencyGps to it.backgroundLiveService }
                .distinctUntilChanged()
                .collect { (highFreq, bgService) ->
                    telemetryCoordinator.syncTrackingMode(
                        highFrequency = highFreq,
                        backgroundServiceEnabled = bgService
                    )
                }
        }
    }

    fun restartLocationTracking() {
        telemetryCoordinator.syncTrackingMode(
            highFrequency = preferences.value.highFrequencyGps,
            backgroundServiceEnabled = preferences.value.backgroundLiveService
        )
    }

    fun stopTrackingOnSignOut() {
        telemetryJob?.cancel()
        telemetryJob = null
        telemetryCoordinator.stopAllTracking()
    }

    fun selectCircle(circleId: String) {
        viewModelScope.launch {
            prefs.setActiveCircleId(circleId)
        }
    }

    fun createCircle(name: String) {
        viewModelScope.launch {
            val res = repository.createCircle(name)
            res.onSuccess {
                _statusBanner.value = "Created E2EE circle \"${it.name}\" (Code: ${it.inviteCode})"
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to create circle"
            }
        }
    }

    fun joinCircle(code: String) {
        viewModelScope.launch {
            val res = repository.joinCircleByInviteCode(code)
            res.onSuccess {
                _statusBanner.value = "Joined encrypted circle!"
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Invalid or expired invite code"
            }
        }
    }

    fun createZone(
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        alertOnEnter: Boolean,
        alertOnExit: Boolean,
        colorHex: String
    ) {
        val circle = activeCircle.value ?: return
        viewModelScope.launch {
            val res = repository.createGeofenceZone(
                circle = circle,
                name = name,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = radiusMeters,
                alertOnEnter = alertOnEnter,
                alertOnExit = alertOnExit,
                colorHex = colorHex
            )
            res.onSuccess {
                _statusBanner.value = "Geofence zone \"$name\" added (${radiusMeters.roundToInt()}m)"
            }.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to create zone"
            }
        }
    }

    fun deleteZone(zoneId: String) {
        val circle = activeCircle.value ?: return
        viewModelScope.launch {
            repository.deleteGeofenceZone(circle.id, zoneId)
        }
    }

    fun sendMessage(body: String, type: CircleMessageType = CircleMessageType.TEXT) {
        val circle = activeCircle.value ?: return
        viewModelScope.launch {
            val res = repository.sendEncryptedMessage(
                circle = circle,
                senderName = currentUserName,
                plaintextBody = body,
                messageType = type,
                isOnline = isOnline.value
            )
            res.onFailure {
                _statusBanner.value = it.localizedMessage ?: "Failed to send message"
            }
        }
    }

    fun sendQuickCheckIn() {
        val t = latestTelemetry.value
        val place = zonesState.value.firstOrNull { z ->
            t != null && LocationAndTelemetryManager.haversineMeters(t.latitude, t.longitude, z.latitude, z.longitude) <= z.radiusMeters
        }?.name ?: "current coordinates"
        val battery = t?.batteryLevel ?: locationManager.readBatteryStatus().first
        sendMessage(
            body = "Checked in safely near $place (Battery $battery%).",
            type = CircleMessageType.CHECK_IN
        )
    }

    fun sendSosPing() {
        val t = latestTelemetry.value
        val coords = if (t != null) "%.5f, %.5f".format(t.latitude, t.longitude) else "last known area"
        sendMessage(
            body = "URGENT PING: Need attention at $coords!",
            type = CircleMessageType.SOS_PING
        )
    }

    fun toggleSharingPaused() {
        telemetryCoordinator.setSharingPaused(!sharingPaused.value)
    }

    fun selectMemberForTrail(memberUid: String?) {
        _selectedMemberForTrail.value = memberUid
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefs.setThemeMode(mode) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setBiometricLockEnabled(enabled) }
    }

    fun unlockBiometric() {
        _isBiometricLocked.value = false
    }

    fun lockBiometricIfEnabled() {
        if (preferences.value.biometricLockEnabled) {
            _isBiometricLocked.value = true
        }
    }

    fun setHighFrequencyGps(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setHighFrequencyGps(enabled)
            telemetryCoordinator.syncTrackingMode(
                highFrequency = enabled,
                backgroundServiceEnabled = preferences.value.backgroundLiveService
            )
        }
    }

    fun setBackgroundLiveService(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setBackgroundLiveService(enabled)
            telemetryCoordinator.syncTrackingMode(
                highFrequency = preferences.value.highFrequencyGps,
                backgroundServiceEnabled = enabled
            )
        }
    }

    fun setOfflineAutoCache(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setOfflineAutoCache(enabled)
            val fix = latestTelemetry.value
            if (enabled && fix != null) {
                offlineStateMapManager.onLocationUpdated(
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    isOnline = isOnline.value,
                    autoCacheEnabled = true
                )
            }
        }
    }

    fun setHomeState(region: StateRegion) {
        viewModelScope.launch {
            prefs.setHomeState(region.code, region.name)
            val downloaded = preferences.value.downloadedStateMaps.any {
                it.code.equals(region.code, ignoreCase = true)
            }
            if (isOnline.value && preferences.value.offlineAutoCache && !downloaded) {
                val fix = latestTelemetry.value
                offlineStateMapManager.downloadSelectedStates(
                    regions = listOf(region),
                    anchorLat = fix?.latitude,
                    anchorLon = fix?.longitude
                )
            }
        }
    }

    fun downloadStateMaps(regions: List<StateRegion>) {
        if (!isOnline.value) {
            _statusBanner.value = "Connect to internet to download offline state maps."
            return
        }
        val fix = latestTelemetry.value
        offlineStateMapManager.downloadSelectedStates(
            regions = regions,
            anchorLat = fix?.latitude,
            anchorLon = fix?.longitude
        )
    }

    fun syncCurrentAndHomeStatesNow() {
        if (!isOnline.value) {
            _statusBanner.value = "Connect to internet to download offline state maps."
            return
        }
        val regions = mutableListOf<StateRegion>()
        currentDetectedState.value?.let { regions += it }
        val homeCode = preferences.value.homeStateCode
        if (homeCode.isNotBlank() && regions.none { it.code.equals(homeCode, ignoreCase = true) }) {
            com.example.ui.map.StateRegionCatalog.findByCodeOrName(homeCode)?.let { regions += it }
        }
        if (regions.isEmpty()) {
            val fix = latestTelemetry.value
            if (fix != null) {
                offlineStateMapManager.onLocationUpdated(fix.latitude, fix.longitude, isOnline = true, autoCacheEnabled = true)
            } else {
                _statusBanner.value = "Waiting for GPS fix or select a state from Settings."
            }
        } else {
            downloadStateMaps(regions)
        }
    }

    fun removeOfflineStateMaps(codes: Set<String>) {
        offlineStateMapManager.removeStateMaps(codes)
    }

    fun setProximityAlertMeters(meters: Float) {
        viewModelScope.launch { prefs.setProximityAlertMeters(meters) }
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun shareCircleInvite(context: Context, circle: Circle) {
        val text = buildString {
            append("Join my encrypted PulseCircle \"${circle.name}\"!\n")
            append("Invite Code: ${circle.inviteCode}\n")
            append("E2EE Key Fingerprint: ${circle.keyFingerprint}")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Join ${circle.name} on PulseCircle")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(com.example.R.string.share_invite_chooser)))
    }

    fun shareLiveLocation(context: Context) {
        val t = latestTelemetry.value
        val battery = t?.batteryLevel ?: locationManager.readBatteryStatus().first
        val text = if (t != null) {
            "My live PulseCircle position: https://maps.google.com/?q=${t.latitude},${t.longitude} • ${t.activityStatus.label} (${(t.speedMps * 3.6).roundToInt()} km/h) • Battery $battery%"
        } else {
            "Checking in on PulseCircle • Battery $battery%"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Live Location Update")
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(com.example.R.string.share_location_chooser)))
    }

    override fun onCleared() {
        super.onCleared()
        connectivityMonitor.release()
    }
}
