package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.crypto.CryptoManager
import com.example.ui.map.DownloadedStateMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsecircle_prefs")

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val biometricLockEnabled: Boolean = false,
    val highFrequencyGps: Boolean = true,
    val backgroundLiveService: Boolean = true,
    val proximityAlertMeters: Float = 250f,
    val offlineAutoCache: Boolean = true,
    val activeCircleId: String = "",
    val homeStateCode: String = "",
    val homeStateName: String = "",
    val downloadedStateMaps: List<DownloadedStateMap> = emptyList()
)

class PreferencesManager(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock")
        val HIGH_FREQ_GPS = booleanPreferencesKey("high_freq_gps")
        val BACKGROUND_LIVE_SERVICE = booleanPreferencesKey("background_live_service")
        val PROXIMITY_METERS = floatPreferencesKey("proximity_meters")
        val OFFLINE_AUTO_CACHE = booleanPreferencesKey("offline_auto_cache")
        val ACTIVE_CIRCLE_ID = stringPreferencesKey("active_circle_id")
        val HOME_STATE_CODE = stringPreferencesKey("home_state_code")
        val HOME_STATE_NAME = stringPreferencesKey("home_state_name")
        val DOWNLOADED_STATE_MAPS = stringPreferencesKey("downloaded_state_maps")
    }

    val preferencesFlow: Flow<UserPreferences> = context.pulseDataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val theme = enumValues<ThemeMode>().firstOrNull { it.name == rawTheme } ?: ThemeMode.DARK
        val rawMaps = prefs[Keys.DOWNLOADED_STATE_MAPS].orEmpty()
        val parsedMaps = if (rawMaps.isBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<DownloadedStateMap>>(rawMaps) }.getOrDefault(emptyList())
        }
        UserPreferences(
            themeMode = theme,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
            highFrequencyGps = prefs[Keys.HIGH_FREQ_GPS] ?: true,
            backgroundLiveService = prefs[Keys.BACKGROUND_LIVE_SERVICE] ?: true,
            proximityAlertMeters = prefs[Keys.PROXIMITY_METERS] ?: 250f,
            offlineAutoCache = prefs[Keys.OFFLINE_AUTO_CACHE] ?: true,
            activeCircleId = prefs[Keys.ACTIVE_CIRCLE_ID] ?: "",
            homeStateCode = prefs[Keys.HOME_STATE_CODE] ?: "",
            homeStateName = prefs[Keys.HOME_STATE_NAME] ?: "",
            downloadedStateMaps = parsedMaps
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.pulseDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setHighFrequencyGps(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.HIGH_FREQ_GPS] = enabled }
    }

    suspend fun setBackgroundLiveService(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.BACKGROUND_LIVE_SERVICE] = enabled }
    }

    suspend fun setProximityAlertMeters(meters: Float) {
        context.pulseDataStore.edit { it[Keys.PROXIMITY_METERS] = meters.coerceIn(50f, 2000f) }
    }

    suspend fun setOfflineAutoCache(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.OFFLINE_AUTO_CACHE] = enabled }
    }

    suspend fun setActiveCircleId(circleId: String) {
        context.pulseDataStore.edit { it[Keys.ACTIVE_CIRCLE_ID] = circleId }
    }

    suspend fun setHomeState(code: String, name: String) {
        context.pulseDataStore.edit {
            it[Keys.HOME_STATE_CODE] = code
            it[Keys.HOME_STATE_NAME] = name
        }
    }

    suspend fun getDownloadedStateMaps(): List<DownloadedStateMap> {
        val raw = context.pulseDataStore.data.first()[Keys.DOWNLOADED_STATE_MAPS].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<DownloadedStateMap>>(raw) }.getOrDefault(emptyList())
    }

    suspend fun upsertDownloadedStateMap(entry: DownloadedStateMap) {
        context.pulseDataStore.edit { prefs ->
            val current = prefs[Keys.DOWNLOADED_STATE_MAPS]
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { json.decodeFromString<List<DownloadedStateMap>>(it) }.getOrDefault(emptyList()) }
                .orEmpty()
            val updated = (current.filterNot { it.code.equals(entry.code, ignoreCase = true) } + entry)
                .sortedBy { it.name }
            prefs[Keys.DOWNLOADED_STATE_MAPS] = json.encodeToString(updated)
        }
    }

    suspend fun removeDownloadedStateMaps(codes: Set<String>) {
        val upper = codes.map { it.uppercase() }.toSet()
        context.pulseDataStore.edit { prefs ->
            val current = prefs[Keys.DOWNLOADED_STATE_MAPS]
                ?.takeIf { it.isNotBlank() }
                ?.let { runCatching { json.decodeFromString<List<DownloadedStateMap>>(it) }.getOrDefault(emptyList()) }
                .orEmpty()
            val updated = current.filterNot { it.code.uppercase() in upper }
            prefs[Keys.DOWNLOADED_STATE_MAPS] = json.encodeToString(updated)
        }
    }

    /**
     * Stores each circle's 256-bit E2EE key locally encrypted at rest via AndroidKeyStore.
     */
    suspend fun saveCircleKey(circleId: String, rawCircleKeyBase64: String) {
        val (cipher, iv) = CryptoManager.encryptLocalAtRest(rawCircleKeyBase64)
        val ctKey = stringPreferencesKey("ck_ct_$circleId")
        val ivKey = stringPreferencesKey("ck_iv_$circleId")
        context.pulseDataStore.edit { prefs ->
            prefs[ctKey] = cipher
            prefs[ivKey] = iv
        }
    }

    suspend fun getCircleKey(circleId: String): String? {
        val prefs = context.pulseDataStore.data.first()
        val ct = prefs[stringPreferencesKey("ck_ct_$circleId")] ?: return null
        val iv = prefs[stringPreferencesKey("ck_iv_$circleId")] ?: return null
        return CryptoManager.decryptLocalAtRest(ct, iv)
    }
}
