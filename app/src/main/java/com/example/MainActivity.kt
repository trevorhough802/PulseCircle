package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.PreferencesManager
import com.example.data.local.PulseDatabase
import com.example.data.local.ThemeMode
import com.example.data.remote.CircleRepository
import com.example.location.ConnectivityMonitor
import com.example.location.GeofenceAndProximityEngine
import com.example.location.LiveTelemetryCoordinator
import com.example.location.LocationAndTelemetryManager
import com.example.ui.PulseViewModel
import com.example.ui.auth.AuthScreen
import com.example.ui.map.OfflineStateMapManager
import com.example.ui.screens.ActivityLogsScreen
import com.example.ui.screens.CircleCommsScreen
import com.example.ui.screens.MapHomeScreen
import com.example.ui.screens.ZonesAndAlertsScreen
import com.example.ui.security.BiometricLockScreen
import com.example.ui.theme.LocalLiquidGlass
import com.example.ui.theme.PulseCircleTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PulseTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    MAP(R.string.nav_map, Icons.Rounded.Explore, Icons.Outlined.Explore),
    ZONES(R.string.nav_zones, Icons.Rounded.Radar, Icons.Outlined.Radar),
    HISTORY(R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History),
    CIRCLE(R.string.nav_circle, Icons.Rounded.Group, Icons.Outlined.Group)
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { PreferencesManager(applicationContext) }
            val userPrefs by prefs.preferencesFlow.collectAsStateWithLifecycle(
                initialValue = com.example.data.local.UserPreferences(themeMode = ThemeMode.DARK)
            )
            PulseCircleTheme(themeMode = userPrefs.themeMode) {
                AppNavigation()
            }
        }
    }
}

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
private fun AppNavigation(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        key(user.uid) {
            AuthenticatedShell(currentUser = user)
        }
    }
}

@Composable
private fun AuthenticatedShell(currentUser: FirebaseUser) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glass = LocalLiquidGlass.current
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: PulseViewModel = viewModel(
        key = currentUser.uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val dao = PulseDatabase.getInstance(app).pulseDao()
                val prefs = PreferencesManager(app)
                val repo = CircleRepository(db = db, dao = dao, prefs = prefs)
                PulseViewModel(
                    repository = repo,
                    prefs = prefs,
                    locationManager = LocationAndTelemetryManager(app),
                    connectivityMonitor = ConnectivityMonitor(app),
                    geofenceEngine = GeofenceAndProximityEngine(app),
                    telemetryCoordinator = LiveTelemetryCoordinator.getInstance(app),
                    offlineStateMapManager = OfflineStateMapManager.getInstance(app),
                    currentUser = currentUser
                )
            }
        }
    )

    val circlesState by viewModel.circlesState.collectAsStateWithLifecycle()
    val activeCircle by viewModel.activeCircle.collectAsStateWithLifecycle()
    val members by viewModel.membersState.collectAsStateWithLifecycle()
    val zones by viewModel.zonesState.collectAsStateWithLifecycle()
    val logs by viewModel.activityLogsState.collectAsStateWithLifecycle()
    val messages by viewModel.messagesState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val pendingSyncCount by viewModel.pendingSyncCount.collectAsStateWithLifecycle()
    val sharingPaused by viewModel.sharingPaused.collectAsStateWithLifecycle()
    val telemetry by viewModel.latestTelemetry.collectAsStateWithLifecycle()
    val lastCloudSyncLatencyMs by viewModel.lastCloudSyncLatencyMs.collectAsStateWithLifecycle()
    val offlineMapProgress by viewModel.offlineMapProgress.collectAsStateWithLifecycle()
    val currentDetectedState by viewModel.currentDetectedState.collectAsStateWithLifecycle()
    val selectedTrailUid by viewModel.selectedMemberForTrail.collectAsStateWithLifecycle()
    val recentAlerts by viewModel.recentAlerts.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isBiometricLocked by viewModel.isBiometricLocked.collectAsStateWithLifecycle()
    val keyFingerprint by viewModel.activeCircleKeyFingerprint.collectAsStateWithLifecycle()
    val rawCircleKey by viewModel.activeCircleRawKey.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(PulseTab.MAP) }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasLocationPermission = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (hasLocationPermission) {
            viewModel.startLocationTrackingIfPermitted()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            viewModel.startLocationTrackingIfPermitted()
        }
    }

    if (currentTab != PulseTab.MAP) {
        BackHandler { currentTab = PulseTab.MAP }
    }

    if (isBiometricLocked) {
        BiometricLockScreen(onUnlocked = { viewModel.unlockBiometric() })
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp
        val navItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val railItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!useNavigationRail) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.75.dp)
                                .background(glass.borderHighlight.copy(alpha = 0.45f))
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            tonalElevation = 0.dp
                        ) {
                            PulseTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    colors = navItemColors,
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                    ) {
                        Spacer(modifier = Modifier.height(12.dp))
                        PulseTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                colors = railItemColors,
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) }
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(0.75.dp)
                            .background(glass.borderHighlight.copy(alpha = 0.40f))
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentTab) {
                        PulseTab.MAP -> MapHomeScreen(
                            viewModel = viewModel,
                            circlesState = circlesState,
                            activeCircle = activeCircle,
                            members = members,
                            zones = zones,
                            logs = logs,
                            telemetry = telemetry,
                            isOnline = isOnline,
                            pendingSyncCount = pendingSyncCount,
                            sharingPaused = sharingPaused,
                            selectedTrailUid = selectedTrailUid,
                            themeMode = preferences.themeMode,
                            highFrequencyGps = preferences.highFrequencyGps,
                            lastCloudSyncLatencyMs = lastCloudSyncLatencyMs,
                            homeStateCode = preferences.homeStateCode,
                            homeStateName = preferences.homeStateName,
                            currentDetectedState = currentDetectedState,
                            downloadedStateMaps = preferences.downloadedStateMaps,
                            offlineMapProgress = offlineMapProgress,
                            hasLocationPermission = hasLocationPermission,
                            onRequestLocationPermission = {
                                locationLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            onOpenMapSettings = {
                                currentTab = PulseTab.CIRCLE
                            }
                        )

                        PulseTab.ZONES -> ZonesAndAlertsScreen(
                            viewModel = viewModel,
                            activeCircle = activeCircle,
                            zones = zones,
                            alerts = recentAlerts,
                            proximityMeters = preferences.proximityAlertMeters,
                            telemetry = telemetry,
                            hasNotificationPermission = hasNotificationPermission,
                            onRequestNotificationPermission = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        )

                        PulseTab.HISTORY -> ActivityLogsScreen(
                            activeCircle = activeCircle,
                            logs = logs,
                            onShowMemberTrailOnMap = { uid ->
                                viewModel.selectMemberForTrail(uid)
                                currentTab = PulseTab.MAP
                            }
                        )

                        PulseTab.CIRCLE -> CircleCommsScreen(
                            viewModel = viewModel,
                            activeCircle = activeCircle,
                            messages = messages,
                            preferences = preferences,
                            currentDetectedState = currentDetectedState,
                            offlineMapProgress = offlineMapProgress,
                            isOnline = isOnline,
                            keyFingerprint = keyFingerprint,
                            rawCircleKey = rawCircleKey,
                            onSignOut = {
                                viewModel.stopTrackingOnSignOut()
                                signOutSafe(credentialManager, scope)
                            }
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = statusBanner != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                    ) {
                        statusBanner?.let { message ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                border = BorderStroke(1.dp, glass.borderHighlight.copy(alpha = 0.55f)),
                                shadowElevation = 10.dp
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    TextButton(onClick = { viewModel.dismissBanner() }) {
                                        Text("OK")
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

private fun signOutSafe(
    credentialManager: CredentialManager,
    scope: CoroutineScope
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
            }
        }
    }
}
