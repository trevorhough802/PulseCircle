package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.data.local.ThemeMode
import com.example.data.local.UserPreferences
import com.example.data.remote.Circle
import com.example.data.remote.CircleMessageType
import com.example.data.remote.DecryptedCircleMessage
import com.example.security.BiometricAuthHelper
import com.example.ui.PulseViewModel
import com.example.ui.components.AmbientBackdrop
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.map.StateMapDownloadProgress
import com.example.ui.map.StateRegion
import com.example.ui.map.StateRegionCatalog
import com.example.ui.theme.LocalLiquidGlass

@Composable
fun CircleCommsScreen(
    viewModel: PulseViewModel,
    activeCircle: Circle?,
    messages: List<DecryptedCircleMessage>,
    preferences: UserPreferences,
    currentDetectedState: StateRegion?,
    offlineMapProgress: StateMapDownloadProgress?,
    isOnline: Boolean,
    keyFingerprint: String,
    rawCircleKey: String,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val activity = context as? FragmentActivity
    val glass = LocalLiquidGlass.current

    var draftMessage by remember { mutableStateOf("") }
    var showCreateCircle by remember { mutableStateOf(false) }
    var showJoinCircle by remember { mutableStateOf(false) }
    var showHomeStatePicker by remember { mutableStateOf(false) }
    var showSelectMapsDialog by remember { mutableStateOf(false) }
    var selectedMapCodes by remember(preferences.downloadedStateMaps) { mutableStateOf(setOf<String>()) }
    var revealKey by remember { mutableStateOf(false) }
    var privacyError by remember { mutableStateOf<String?>(null) }

    val userInitials = remember(viewModel.currentUserName) {
        viewModel.currentUserName
            .trim()
            .split(" ")
            .filter { it.isNotEmpty() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "U" }
    }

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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            MaterialTheme.colorScheme.primary,
                                            MaterialTheme.colorScheme.secondary
                                        )
                                    )
                                )
                                .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = userInitials,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Column {
                            Text(
                                text = "Circle & Security",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = viewModel.currentUserName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    LiquidGlassPill(
                        text = if (keyFingerprint.isNotBlank()) "Key $keyFingerprint" else "E2EE Ready",
                        icon = Icons.Rounded.Lock,
                        dotColor = glass.liveGreen,
                        pulsingDot = keyFingerprint.isNotBlank(),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // 1. Circle Coordination & Social Sharing
            item {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentGlow = MaterialTheme.colorScheme.primary
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activeCircle?.name ?: "No Active Circle",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (activeCircle != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "${activeCircle.memberUids.size} members",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        if (activeCircle != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                                    .border(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                        RoundedCornerShape(14.dp)
                                    )
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Invite Code",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = activeCircle.inviteCode,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.shareCircleInvite(context, activeCircle) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("social_share_invite_button")
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share Invite")
                                }
                                OutlinedButton(
                                    onClick = { viewModel.shareLiveLocation(context) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("social_share_pin_button")
                                ) {
                                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Share Pin")
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showCreateCircle = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New Circle")
                            }
                            OutlinedButton(
                                onClick = { showJoinCircle = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Join by Code")
                            }
                        }
                    }
                }
            }

            // 2. E2EE Shared Communication Log (Coordination Chat)
            if (activeCircle != null) {
                item {
                    LiquidGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        accentGlow = MaterialTheme.colorScheme.secondary
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Encrypted Comms Log",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "AES-256-GCM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            // Quick group coordination actions
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.sendQuickCheckIn()
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = glass.liveGreen.copy(alpha = 0.12f),
                                        contentColor = glass.liveGreen
                                    ),
                                    border = BorderStroke(1.dp, glass.liveGreen.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_checkin_button"),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Check-In", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.sendSosPing()
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = glass.urgentCoral.copy(alpha = 0.14f),
                                        contentColor = glass.urgentCoral
                                    ),
                                    border = BorderStroke(1.dp, glass.urgentCoral.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_sos_button"),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Rounded.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("SOS Ping", style = MaterialTheme.typography.labelMedium)
                                }
                            }

                            if (messages.isEmpty()) {
                                Text(
                                    text = "Send an end-to-end encrypted coordination message. Ciphertext only leaves your device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    messages.takeLast(12).forEach { msg ->
                                        val isMine = msg.senderId == viewModel.currentUserId
                                        val bubbleAccent = when (msg.messageType) {
                                            CircleMessageType.SOS_PING -> glass.urgentCoral
                                            CircleMessageType.CHECK_IN -> glass.liveGreen
                                            else -> if (isMine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                        }
                                        val bubbleShape = if (isMine) {
                                            RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp)
                                        } else {
                                            RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp)
                                        }
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            Column(
                                                modifier = Modifier
                                                    .align(if (isMine) Alignment.CenterEnd else Alignment.CenterStart)
                                                    .widthIn(max = 310.dp)
                                                    .clip(bubbleShape)
                                                    .background(bubbleAccent.copy(alpha = if (isMine) 0.18f else 0.12f))
                                                    .border(
                                                        0.85.dp,
                                                        bubbleAccent.copy(alpha = 0.35f),
                                                        bubbleShape
                                                    )
                                                    .padding(horizontal = 12.dp, vertical = 9.dp)
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = "${msg.senderName} • ${msg.messageType.label}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = bubbleAccent
                                                    )
                                                    Text(
                                                        text = DateUtils.getRelativeTimeSpanString(
                                                            msg.createdAtMillis,
                                                            System.currentTimeMillis(),
                                                            DateUtils.SECOND_IN_MILLIS
                                                        ).toString(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = msg.body,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (msg.pendingSync) {
                                                    Text(
                                                        text = "Queued offline • will sync automatically",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = glass.offlineAmber
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = draftMessage,
                                    onValueChange = { if (it.length <= 400) draftMessage = it },
                                    placeholder = { Text("Encrypted message...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("encrypted_chat_input")
                                )
                                val canSend = draftMessage.trim().isNotEmpty()
                                Surface(
                                    onClick = {
                                        if (canSend) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            viewModel.sendMessage(draftMessage)
                                            draftMessage = ""
                                        }
                                    },
                                    enabled = canSend,
                                    shape = CircleShape,
                                    color = if (canSend) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("send_encrypted_chat_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = "Send encrypted message",
                                            tint = if (canSend) {
                                                MaterialTheme.colorScheme.onPrimary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Privacy, Biometrics, GPS Frequency & Theme
            item {
                LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(
                            text = "Privacy & Telemetry Controls",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        SettingToggleRow(
                            icon = Icons.Rounded.Fingerprint,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Biometric App Lock",
                            subtitle = "Require fingerprint, face, or device PIN on unlock.",
                            checked = preferences.biometricLockEnabled,
                            onCheckedChange = { enable ->
                                privacyError = null
                                if (enable) {
                                    if (activity != null && BiometricAuthHelper.canAuthenticate(activity)) {
                                        BiometricAuthHelper.authenticate(
                                            activity = activity,
                                            title = "Enable Biometric Lock",
                                            subtitle = "Confirm identity to enable privacy lock",
                                            onSuccess = { viewModel.setBiometricLockEnabled(true) },
                                            onError = { msg -> privacyError = msg }
                                        )
                                    } else {
                                        privacyError = "Configure a fingerprint or PIN in Android Settings first."
                                    }
                                } else {
                                    viewModel.setBiometricLockEnabled(false)
                                }
                            },
                            switchTag = "biometric_lock_switch"
                        )

                        if (privacyError != null) {
                            Text(
                                text = privacyError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        SettingToggleRow(
                            icon = Icons.Rounded.Speed,
                            iconTint = MaterialTheme.colorScheme.secondary,
                            title = "Turbo Real-Time GPS (0.5–1s)",
                            subtitle = "Dual GPS + unbatched Fused 1Hz tracking with 0m threshold. Uses more battery.",
                            checked = preferences.highFrequencyGps,
                            onCheckedChange = { viewModel.setHighFrequencyGps(it) },
                            switchTag = "high_freq_gps_switch"
                        )

                        SettingToggleRow(
                            icon = Icons.Rounded.Sync,
                            iconTint = glass.liveGreen,
                            title = "Continuous Background Sync",
                            subtitle = "Keeps live location & geofence alerts active via a foreground service when minimized.",
                            checked = preferences.backgroundLiveService,
                            onCheckedChange = { viewModel.setBackgroundLiveService(it) },
                            switchTag = "background_live_service_switch"
                        )

                        Text("Appearance", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                                )
                            }
                        }

                        if (rawCircleKey.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    if (!revealKey && activity != null && BiometricAuthHelper.canAuthenticate(activity)) {
                                        BiometricAuthHelper.authenticate(
                                            activity = activity,
                                            title = "Inspect E2EE Key",
                                            subtitle = "Verify identity to view circle encryption key",
                                            onSuccess = { revealKey = true },
                                            onError = { privacyError = it }
                                        )
                                    } else {
                                        revealKey = !revealKey
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (revealKey) "Hide E2EE Key" else "Inspect Circle E2EE Key")
                            }
                            if (revealKey) {
                                Text(
                                    text = "Fingerprint: $keyFingerprint\nAES-256 Key: $rawCircleKey",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        if (preferences.biometricLockEnabled) {
                            OutlinedButton(
                                onClick = { viewModel.lockBiometricIfEnabled() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Lock App Now")
                            }
                        }

                        Button(
                            onClick = onSignOut,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }

            // 4. Offline State Maps Manager (Whole-State + Home/Current Dual Sync + Select & Remove)
            item {
                LiquidGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentGlow = MaterialTheme.colorScheme.secondary
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SettingIconMedallion(
                                    icon = Icons.Rounded.Map,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = "Offline State Maps",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "${preferences.downloadedStateMaps.size} saved",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        SettingToggleRow(
                            icon = Icons.Rounded.CloudDownload,
                            iconTint = MaterialTheme.colorScheme.primary,
                            title = "Auto-Cache State Maps",
                            subtitle = "Downloads your entire current state—plus your Home State when traveling out of state.",
                            checked = preferences.offlineAutoCache,
                            onCheckedChange = { viewModel.setOfflineAutoCache(it) },
                            switchTag = "auto_state_maps_switch"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                SettingIconMedallion(
                                    icon = Icons.Rounded.Home,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Column {
                                    Text("Home State", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = if (preferences.homeStateName.isNotBlank()) {
                                            "${preferences.homeStateName} (${preferences.homeStateCode})"
                                        } else {
                                            "Auto-detect on next GPS fix"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    if (currentDetectedState != null) {
                                        val dual = preferences.homeStateCode.isNotBlank() &&
                                            !preferences.homeStateCode.equals(currentDetectedState.code, ignoreCase = true)
                                        Text(
                                            text = if (dual) {
                                                "Currently in ${currentDetectedState.name} • Dual-state sync active"
                                            } else {
                                                "Currently in ${currentDetectedState.name}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = { showHomeStatePicker = true },
                                modifier = Modifier.testTag("home_state_selector_button")
                            ) {
                                Text("Change")
                            }
                        }

                        if (offlineMapProgress != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { offlineMapProgress.fraction },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = if (offlineMapProgress.isRemoving) {
                                        "Removing ${offlineMapProgress.stateName}..."
                                    } else {
                                        "Downloading ${offlineMapProgress.stateName}: ${offlineMapProgress.completedTiles} / ${offlineMapProgress.totalTiles} tiles"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showSelectMapsDialog = true },
                                enabled = isOnline && offlineMapProgress == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_state_maps_button")
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Select States")
                            }
                            OutlinedButton(
                                onClick = { viewModel.syncCurrentAndHomeStatesNow() },
                                enabled = isOnline && offlineMapProgress == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("sync_home_current_states_button")
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Active")
                            }
                        }

                        if (preferences.downloadedStateMaps.isEmpty()) {
                            Text(
                                text = "No offline state maps downloaded yet. Tap Select States or wait for GPS lock to download your state.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Saved Offline Maps",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                TextButton(
                                    onClick = {
                                        selectedMapCodes = if (selectedMapCodes.size == preferences.downloadedStateMaps.size) {
                                            emptySet()
                                        } else {
                                            preferences.downloadedStateMaps.map { it.code }.toSet()
                                        }
                                    }
                                ) {
                                    Text(
                                        if (selectedMapCodes.size == preferences.downloadedStateMaps.size) {
                                            "Deselect All"
                                        } else {
                                            "Select All"
                                        }
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                preferences.downloadedStateMaps.forEach { stateMap ->
                                    val isSelected = stateMap.code in selectedMapCodes
                                    val isHome = stateMap.code.equals(preferences.homeStateCode, ignoreCase = true)
                                    val isCurrent = currentDetectedState?.code.equals(stateMap.code, ignoreCase = true)
                                    val mb = stateMap.sizeBytes / (1024.0 * 1024.0)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (isSelected) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                                }
                                            )
                                            .border(
                                                width = 0.75.dp,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                                } else {
                                                    glass.borderSubtle
                                                },
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clickable {
                                                selectedMapCodes = if (isSelected) {
                                                    selectedMapCodes - stateMap.code
                                                } else {
                                                    selectedMapCodes + stateMap.code
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                selectedMapCodes = if (checked) {
                                                    selectedMapCodes + stateMap.code
                                                } else {
                                                    selectedMapCodes - stateMap.code
                                                }
                                            },
                                            modifier = Modifier.testTag("select_map_checkbox_${stateMap.code}")
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            val tags = listOfNotNull(
                                                if (isHome) "Home" else null,
                                                if (isCurrent) "Current" else null
                                            ).joinToString(" • ")
                                            Text(
                                                text = if (tags.isNotBlank()) "${stateMap.name} ($tags)" else stateMap.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Zoom ${stateMap.minZoom}–${stateMap.maxZoom} • ${stateMap.tileCount} tiles (${"%.1f".format(mb)} MB)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.removeOfflineStateMaps(setOf(stateMap.code)) },
                                            enabled = offlineMapProgress == null,
                                            modifier = Modifier.testTag("remove_map_${stateMap.code}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Remove ${stateMap.name} map",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }

                            if (selectedMapCodes.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        viewModel.removeOfflineStateMaps(selectedMapCodes)
                                        selectedMapCodes = emptySet()
                                    },
                                    enabled = offlineMapProgress == null,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.18f),
                                        contentColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("remove_selected_maps_button")
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Remove Selected (${selectedMapCodes.size})")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateCircle) {
        CreateCircleDialog(
            onDismiss = { showCreateCircle = false },
            onCreate = {
                viewModel.createCircle(it)
                showCreateCircle = false
            }
        )
    }

    if (showJoinCircle) {
        JoinCircleDialog(
            onDismiss = { showJoinCircle = false },
            onJoin = {
                viewModel.joinCircle(it)
                showJoinCircle = false
            }
        )
    }

    if (showHomeStatePicker) {
        HomeStatePickerDialog(
            currentHomeCode = preferences.homeStateCode,
            detectedState = currentDetectedState,
            onDismiss = { showHomeStatePicker = false },
            onSelect = { region ->
                viewModel.setHomeState(region)
                showHomeStatePicker = false
            }
        )
    }

    if (showSelectMapsDialog) {
        SelectStateMapsDialog(
            alreadyDownloadedCodes = preferences.downloadedStateMaps.map { it.code.uppercase() }.toSet(),
            detectedState = currentDetectedState,
            onDismiss = { showSelectMapsDialog = false },
            onDownload = { regions ->
                viewModel.downloadStateMaps(regions)
                showSelectMapsDialog = false
            }
        )
    }
}

@Composable
private fun HomeStatePickerDialog(
    currentHomeCode: String,
    detectedState: StateRegion?,
    onDismiss: () -> Unit,
    onSelect: (StateRegion) -> Unit
) {
    var search by remember { mutableStateOf("") }
    val allStates = remember(detectedState) {
        if (detectedState != null && StateRegionCatalog.usStates.none { it.code.equals(detectedState.code, ignoreCase = true) }) {
            listOf(detectedState) + StateRegionCatalog.usStates
        } else {
            StateRegionCatalog.usStates
        }
    }
    val filtered = remember(search, allStates) {
        val q = search.trim()
        if (q.isEmpty()) allStates else allStates.filter {
            it.name.contains(q, ignoreCase = true) || it.code.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Home State") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search state") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.code }) { region ->
                        val isCurrentHome = region.code.equals(currentHomeCode, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (isCurrentHome) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                                    },
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelect(region) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${region.name} (${region.code})", style = MaterialTheme.typography.bodyMedium)
                            if (isCurrentHome) {
                                Text("Home", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SelectStateMapsDialog(
    alreadyDownloadedCodes: Set<String>,
    detectedState: StateRegion?,
    onDismiss: () -> Unit,
    onDownload: (List<StateRegion>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedCodes by remember { mutableStateOf(setOf<String>()) }
    val allStates = remember(detectedState) {
        if (detectedState != null && StateRegionCatalog.usStates.none { it.code.equals(detectedState.code, ignoreCase = true) }) {
            listOf(detectedState) + StateRegionCatalog.usStates
        } else {
            StateRegionCatalog.usStates
        }
    }
    val filtered = remember(search, allStates) {
        val q = search.trim()
        if (q.isEmpty()) allStates else allStates.filter {
            it.name.contains(q, ignoreCase = true) || it.code.contains(q, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select State Maps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Select one or more states to cache their entire offline map.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Search state") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered, key = { it.code }) { region ->
                        val checked = region.code in selectedCodes
                        val cached = region.code.uppercase() in alreadyDownloadedCodes
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedCodes = if (checked) selectedCodes - region.code else selectedCodes + region.code
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    selectedCodes = if (isChecked) selectedCodes + region.code else selectedCodes - region.code
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${region.name} (${region.code})", style = MaterialTheme.typography.bodyMedium)
                                if (cached) {
                                    Text(
                                        text = "Already downloaded",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val regions = allStates.filter { it.code in selectedCodes }
                    onDownload(regions)
                },
                enabled = selectedCodes.isNotEmpty()
            ) {
                Text("Download (${selectedCodes.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SettingIconMedallion(
    icon: ImageVector,
    tint: Color
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(0.75.dp, tint.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp)
        ) {
            SettingIconMedallion(icon = icon, tint = iconTint)
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTag)
        )
    }
}

