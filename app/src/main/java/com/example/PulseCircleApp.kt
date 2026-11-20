package com.example

import android.app.Application
import android.preference.PreferenceManager
import com.example.notifications.AlertNotificationManager
import org.osmdroid.config.Configuration
import java.io.File

class PulseCircleApp : Application() {
    override fun onCreate() {
        super.onCreate()
        configureOsmdroid()
        AlertNotificationManager.ensureChannels(this)
    }

    private fun configureOsmdroid() {
        val config = Configuration.getInstance()
        @Suppress("DEPRECATION")
        config.load(this, PreferenceManager.getDefaultSharedPreferences(this))
        config.userAgentValue = packageName
        val tileCacheDir = File(filesDir, "osmdroid_tiles")
        if (!tileCacheDir.exists()) {
            tileCacheDir.mkdirs()
        }
        config.osmdroidBasePath = File(filesDir, "osmdroid")
        config.osmdroidTileCache = tileCacheDir
        // Generous offline tile cache (1 GB max, 850 MB trim) to hold multiple entire states offline
        config.tileFileSystemCacheMaxBytes = 1024L * 1024L * 1024L
        config.tileFileSystemCacheTrimBytes = 850L * 1024L * 1024L
        config.expirationOverrideDuration = 1000L * 60L * 60L * 24L * 30L // 30 days offline validity
    }
}
