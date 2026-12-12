package com.freepodcast.core.backup

import com.freepodcast.core.settings.AppThemeMode
import com.freepodcast.core.settings.AutoBackupFrequency
import com.freepodcast.core.settings.BufferProfile
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.playback.SleepTimerPreferencePolicy
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FullBackupSerializationTest {

    private val backupJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    @Test
    fun payload_roundTripPreservesAllSectionsAndFields() {
        val original = FreePodcastBackupPayload(
            version = FreePodcastBackupPayload.BACKUP_SCHEMA_VERSION,
            exportedAt = 1_700_000_000_000L,
            settings = BackupSettings(
                wifiOnlyDownloadsAndSync = false,
                blockStreamingOnMobileData = true,
                bufferProfile = BufferProfile.LOW_COVERAGE.name,
                hardwareOffloadEnabled = false,
                skipSilenceEnabled = true,
                voiceBoostEnabled = true,
                seekBackSeconds = 10,
                seekForwardSeconds = 45,
                defaultPlaybackSpeed = 1.25f,
                syncIntervalHours = 6,
                globalAutoCleanup = false,
                themeMode = AppThemeMode.LIGHT.name,
                autoBackupFrequency = AutoBackupFrequency.DAILY.name,
            ),
            subscriptions = listOf(
                BackupSubscription(
                    sourceType = SourceType.PODCAST.name,
                    title = "Kotlin Unpacked",
                    author = "JetBrains & Friends",
                    description = "Deep dives into Kotlin",
                    feedUrl = "https://example.com/kotlin.xml",
                    streamUrl = null,
                    artworkUrl = "https://example.com/art.jpg",
                    websiteUrl = "https://example.com",
                    autoCleanupPlayed = false,
                    autoDownloadNew = true,
                    isFavorite = true,
                    preferredSpeed = 1.5f,
                ),
                BackupSubscription(
                    sourceType = SourceType.RADIO.name,
                    title = "Groove Salad",
                    feedUrl = "https://somafm.com/groovesalad",
                    streamUrl = "https://ice1.somafm.com/groovesalad-128-mp3",
                    autoDownloadNew = false,
                    preferredSpeed = null,
                ),
            ),
            episodeProgress = listOf(
                BackupEpisodeProgress(
                    subscriptionFeedUrl = "https://example.com/kotlin.xml",
                    episodeGuid = "ep-001",
                    positionMs = 420_000L,
                    durationMs = 1_800_000L,
                    isPlayed = false,
                    lastPlayedAt = 1_699_999_000_000L,
                ),
            ),
            bookmarks = listOf(
                BackupBookmark(
                    subscriptionFeedUrl = "https://example.com/kotlin.xml",
                    episodeGuid = "ep-001",
                    positionMs = 123_456L,
                    note = "Great benchmark tip",
                    createdAt = 1_699_998_000_000L,
                ),
            ),
            episodeStubs = listOf(
                BackupEpisodeStub(
                    subscriptionFeedUrl = "https://example.com/kotlin.xml",
                    guid = "ep-001",
                    title = "Coroutines Under the Hood",
                    audioUrl = "https://cdn.example.com/ep-001.mp3",
                    mimeType = "audio/mpeg",
                    durationMs = 1_800_000L,
                    publishedAt = 1_699_000_000_000L,
                    artworkUrl = "https://example.com/ep-art.jpg",
                ),
            ),
        )

        val encoded = backupJson.encodeToString(FreePodcastBackupPayload.serializer(), original)
        assertTrue(encoded.contains("preferredSpeed"))
        assertTrue(encoded.contains("autoDownloadNew"))
        assertTrue(encoded.contains("episodeStubs"))
        assertTrue(encoded.contains("autoBackupFrequency"))

        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun payload_decodesMinimalLegacyV1JsonWithSafeDefaults() {
        val legacyJson = """
            {
              "version": 1,
              "exportedAt": 1680000000000,
              "settings": {
                "wifiOnlyDownloadsAndSync": true,
                "bufferProfile": "BATTERY_SAVER",
                "themeMode": "OLED_BLACK",
                "unknownFutureSetting": 42
              },
              "subscriptions": [
                {
                  "title": "Legacy Show",
                  "feedUrl": "https://legacy.example.com/rss.xml"
                }
              ],
              "episodeProgress": [
                {
                  "subscriptionFeedUrl": "https://legacy.example.com/rss.xml",
                  "episodeGuid": "legacy-ep-1",
                  "positionMs": 60000
                }
              ],
              "bookmarks": [
                {
                  "subscriptionFeedUrl": "https://legacy.example.com/rss.xml",
                  "episodeGuid": "legacy-ep-1",
                  "positionMs": 30000
                }
              ]
            }
        """.trimIndent()

        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), legacyJson)

        assertEquals(1, decoded.version)
        assertEquals(1680000000000L, decoded.exportedAt)
        assertEquals(AutoBackupFrequency.WEEKLY.name, decoded.settings.autoBackupFrequency)
        assertTrue(decoded.episodeStubs.isEmpty())

        val sub = decoded.subscriptions.single()
        assertEquals("Legacy Show", sub.title)
        assertEquals(SourceType.PODCAST.name, sub.sourceType)
        assertNull(sub.preferredSpeed)
        assertFalse(sub.autoDownloadNew)

        val progress = decoded.episodeProgress.single()
        assertEquals(60_000L, progress.positionMs)
        assertEquals(0L, progress.durationMs)
        assertFalse(progress.isPlayed)
        assertNull(progress.lastPlayedAt)

        val bookmark = decoded.bookmarks.single()
        assertEquals(30_000L, bookmark.positionMs)
        assertEquals("", bookmark.note)
    }

    @Test
    fun payload_decodesLegacyV2JsonWithoutNewPlaybackFieldsUsingDefaults() {
        val legacyV2Json = """
            {
              "version": 2,
              "exportedAt": 1700000000000,
              "settings": {
                "wifiOnlyDownloadsAndSync": false,
                "seekBackSeconds": 10,
                "seekForwardSeconds": 45
              },
              "subscriptions": [
                {
                  "sourceType": "PODCAST",
                  "title": "Legacy V2 Podcast",
                  "feedUrl": "https://legacy-v2.example.com/rss.xml",
                  "customOrder": 2,
                  "isPrivate": true
                }
              ]
            }
        """.trimIndent()

        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), legacyV2Json)

        assertEquals(2, decoded.version)
        assertEquals(
            SleepTimerPreferencePolicy.DEFAULT_MINUTES,
            decoded.settings.lastSleepTimerMinutes,
        )
        assertEquals(30, decoded.settings.lastSleepTimerMinutes)

        val sub = decoded.subscriptions.single()
        assertEquals(0, sub.skipIntroSec)
        assertEquals(0, sub.skipOutroSec)
    }

    @Test
    fun payload_roundTripPreservesSkipIntroOutroAndSleepTimerMinutes() {
        val original = FreePodcastBackupPayload(
            version = FreePodcastBackupPayload.BACKUP_SCHEMA_VERSION,
            exportedAt = 1_710_000_000_000L,
            settings = BackupSettings(
                lastSleepTimerMinutes = 45,
            ),
            subscriptions = listOf(
                BackupSubscription(
                    title = "Skip Configured Show",
                    feedUrl = "https://example.com/skip-show.xml",
                    skipIntroSec = 25,
                    skipOutroSec = 40,
                ),
            ),
        )

        val encoded = backupJson.encodeToString(FreePodcastBackupPayload.serializer(), original)
        assertTrue(encoded.contains("lastSleepTimerMinutes"))
        assertTrue(encoded.contains("skipIntroSec"))
        assertTrue(encoded.contains("skipOutroSec"))

        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), encoded)
        assertEquals(45, decoded.settings.lastSleepTimerMinutes)
        assertEquals(25, decoded.subscriptions.single().skipIntroSec)
        assertEquals(40, decoded.subscriptions.single().skipOutroSec)
        assertEquals(original, decoded)
    }
}
