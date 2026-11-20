package com.example

import com.example.crypto.CryptoManager
import com.example.data.remote.ActivityStatus
import com.example.location.LocationAndTelemetryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PulseCircleUnitTest {

    @Test
    fun circleAes256GcmEncryptionRoundTrip() {
        val key = CryptoManager.generateCircleKeyBase64()
        val fingerprint = CryptoManager.computeKeyFingerprint(key)
        assertEquals(9, fingerprint.length) // XXXX-XXXX

        val secretMessage = "Arrived safely at Basecamp • Battery 84%"
        val envelope = CryptoManager.encryptWithCircleKey(secretMessage, key)

        assertNotEquals(secretMessage, envelope.ciphertextBase64)
        assertEquals(fingerprint, envelope.keyFingerprint)

        val decrypted = CryptoManager.decryptWithCircleKey(
            envelope.ciphertextBase64,
            envelope.ivBase64,
            key
        )
        assertEquals(secretMessage, decrypted)

        val wrongKey = CryptoManager.generateCircleKeyBase64()
        val failed = CryptoManager.decryptWithCircleKey(
            envelope.ciphertextBase64,
            envelope.ivBase64,
            wrongKey
        )
        assertNull(failed)
    }

    @Test
    fun localAtRestEncryptionRoundTrip() {
        val secret = "37.7749,-122.4194|FamilyOrbitKey"
        val (ct, iv) = CryptoManager.encryptLocalAtRest(secret)
        val plain = CryptoManager.decryptLocalAtRest(ct, iv)
        assertEquals(secret, plain)
    }

    @Test
    fun speedClassificationAndHaversineDistance() {
        assertEquals(ActivityStatus.STILL, ActivityStatus.fromSpeedMps(0.2))
        assertEquals(ActivityStatus.WALKING, ActivityStatus.fromSpeedMps(1.5))
        assertEquals(ActivityStatus.DRIVING, ActivityStatus.fromSpeedMps(14.0))

        val dist = LocationAndTelemetryManager.haversineMeters(
            37.7749, -122.4194,
            37.7759, -122.4194
        )
        assertNotNull(dist)
        assertTrue(dist in 100.0..125.0)
    }

    @Test
    fun dualProviderFixDeduplicationAndMovementAcceptance() {
        val prev = android.location.Location("gps").apply {
            latitude = 37.7749
            longitude = -122.4194
            time = 10_000L
        }
        // Identical duplicate from second provider 100ms later should be suppressed
        val echo = android.location.Location("fused").apply {
            latitude = 37.7749
            longitude = -122.4194
            time = 10_100L
        }
        org.junit.Assert.assertFalse(
            LocationAndTelemetryManager.shouldAcceptFix(
                candidate = echo,
                previous = prev,
                nowMs = 10_100L,
                lastEmitWallMs = 10_000L,
                highFrequency = true
            )
        )

        // Genuine movement 150ms later (>= 1.5m) should be accepted immediately in Turbo mode
        val moved = android.location.Location("gps").apply {
            latitude = 37.77505
            longitude = -122.4194
            time = 10_150L
        }
        assertTrue(
            LocationAndTelemetryManager.shouldAcceptFix(
                candidate = moved,
                previous = prev,
                nowMs = 10_150L,
                lastEmitWallMs = 10_000L,
                highFrequency = true
            )
        )

        // Heartbeat fix at 500ms+ with same coords should be accepted in Turbo mode
        val heartbeat = android.location.Location("fused").apply {
            latitude = 37.7749
            longitude = -122.4194
            time = 10_500L
        }
        assertTrue(
            LocationAndTelemetryManager.shouldAcceptFix(
                candidate = heartbeat,
                previous = prev,
                nowMs = 10_500L,
                lastEmitWallMs = 10_000L,
                highFrequency = true
            )
        )
    }

    @Test
    fun stateCatalogDetectionAndAdaptiveWholeStateZoom() {
        val sfState = com.example.ui.map.StateRegionCatalog.findByCoordinatesFallback(37.7749, -122.4194)
        assertEquals("CA", sfState?.code)
        assertEquals("California", sfState?.name)

        val vegasState = com.example.ui.map.StateRegionCatalog.findByCoordinatesFallback(36.1699, -115.1398)
        assertEquals("NV", vegasState?.code)

        val dcState = com.example.ui.map.StateRegionCatalog.findByCoordinatesFallback(38.9072, -77.0369)
        assertEquals("DC", dcState?.code)

        val (minZoom, maxZoom) = com.example.ui.map.StateRegionCatalog.computeOptimalZoomRange(sfState!!)
        assertEquals(5, minZoom)
        assertTrue(maxZoom in 7..12)
        val tileTotal = com.example.ui.map.StateRegionCatalog.countTilesForRegion(sfState, minZoom, maxZoom)
        assertTrue(tileTotal in 1..2600)
    }
}
