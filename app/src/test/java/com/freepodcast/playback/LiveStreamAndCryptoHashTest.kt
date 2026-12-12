package com.freepodcast.playback

import com.freepodcast.core.security.CryptoHash
import com.freepodcast.core.settings.BufferProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveStreamAndCryptoHashTest {

    @Test
    fun liveStreamPausePolicy_ordersProfilesCorrectly() {
        val lowDataStale = LiveStreamPausePolicy.staleThresholdMs(BufferProfile.LOW_DATA)
        val batteryStale = LiveStreamPausePolicy.staleThresholdMs(BufferProfile.BATTERY_SAVER)
        val lowCovStale = LiveStreamPausePolicy.staleThresholdMs(BufferProfile.LOW_COVERAGE)

        assertTrue(lowDataStale < batteryStale)
        assertTrue(batteryStale < lowCovStale)

        val lowDataRelease = LiveStreamPausePolicy.releaseDelayMs(BufferProfile.LOW_DATA)
        val batteryRelease = LiveStreamPausePolicy.releaseDelayMs(BufferProfile.BATTERY_SAVER)
        val lowCovRelease = LiveStreamPausePolicy.releaseDelayMs(BufferProfile.LOW_COVERAGE)

        assertTrue(lowDataRelease < batteryRelease)
        assertTrue(batteryRelease < lowCovRelease)

        for (profile in BufferProfile.entries) {
            assertTrue(
                "releaseDelayMs should exceed staleThresholdMs for $profile",
                LiveStreamPausePolicy.releaseDelayMs(profile) > LiveStreamPausePolicy.staleThresholdMs(profile),
            )
        }
    }

    @Test
    fun liveStreamPausePolicy_reconnectBoundariesAcrossAllProfiles() {
        val fiveSeconds = 5_000L
        val tenSeconds = 10_000L
        val twentySeconds = 20_000L
        val thirtyFiveSeconds = 35_000L
        val tenMinutes = 600_000L

        // LOW_DATA threshold = 10s
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(fiveSeconds, BufferProfile.LOW_DATA))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(9_999L, BufferProfile.LOW_DATA))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(tenSeconds, BufferProfile.LOW_DATA))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(twentySeconds, BufferProfile.LOW_DATA))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(thirtyFiveSeconds, BufferProfile.LOW_DATA))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(tenMinutes, BufferProfile.LOW_DATA))

        // BATTERY_SAVER threshold = 20s
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(fiveSeconds, BufferProfile.BATTERY_SAVER))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(tenSeconds, BufferProfile.BATTERY_SAVER))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(19_999L, BufferProfile.BATTERY_SAVER))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(twentySeconds, BufferProfile.BATTERY_SAVER))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(thirtyFiveSeconds, BufferProfile.BATTERY_SAVER))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(tenMinutes, BufferProfile.BATTERY_SAVER))

        // LOW_COVERAGE threshold = 35s
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(fiveSeconds, BufferProfile.LOW_COVERAGE))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(tenSeconds, BufferProfile.LOW_COVERAGE))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(twentySeconds, BufferProfile.LOW_COVERAGE))
        assertFalse(LiveStreamPausePolicy.shouldReconnectToLive(34_999L, BufferProfile.LOW_COVERAGE))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(thirtyFiveSeconds, BufferProfile.LOW_COVERAGE))
        assertTrue(LiveStreamPausePolicy.shouldReconnectToLive(tenMinutes, BufferProfile.LOW_COVERAGE))
    }

    @Test
    fun cryptoHash_sha256MatchesNistVectorAndTruncates() {
        val full = CryptoHash.sha256Hex("abc")
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            full,
        )
        assertEquals(64, full.length)

        val truncated = CryptoHash.sha256Hex("abc", maxHexChars = 16)
        assertEquals("ba7816bf8f01cfea", truncated)
        assertEquals(16, truncated.length)
    }

    @Test
    fun cryptoHash_sha256IsDeterministicAndCollisionResistant() {
        val urlA = "https://cdn.example.com/podcasts/ep101.mp3?token=abc"
        val urlB = "https://cdn.example.com/podcasts/ep102.mp3?token=abc"
        val urlC = "https://cdn.example.com/podcasts/ep101.mp3?token=abd"

        assertEquals(CryptoHash.sha256Hex(urlA, 16), CryptoHash.sha256Hex(urlA, 16))
        assertNotEquals(CryptoHash.sha256Hex(urlA, 16), CryptoHash.sha256Hex(urlB, 16))
        assertNotEquals(CryptoHash.sha256Hex(urlA, 16), CryptoHash.sha256Hex(urlC, 16))
    }

    @Test
    fun cryptoHash_podcastIndexLegacySha1MatchesVector() {
        assertEquals(
            "a9993e364706816aba3e25717850c26c9cd0d89d",
            CryptoHash.podcastIndexLegacyApiV1AuthSha1("abc"),
        )
    }
}
