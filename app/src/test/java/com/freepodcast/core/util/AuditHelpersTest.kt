package com.freepodcast.core.util

import com.freepodcast.ui.components.CompactDateBucket
import com.freepodcast.ui.components.GridSwapResult
import com.freepodcast.ui.components.classifyCompactDateBucket
import com.freepodcast.ui.components.computeDownloadPercent
import com.freepodcast.ui.components.computeGridSwap
import com.freepodcast.ui.components.formatBytesMb
import com.freepodcast.ui.components.formatCompactHoursMinutes
import com.freepodcast.ui.components.formatCompactStorageSize
import com.freepodcast.ui.components.formatSpeedBytesPerSec
import com.freepodcast.ui.components.moveListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.util.TimeZone

class AuditHelpersTest {

    // --- DeepLinkParser ---

    @Test
    fun normalizeFeedDeepLink_supportsStandardAndCaseInsensitiveSchemes() {
        assertEquals(
            "https://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("pcast://example.com/rss"),
        )
        assertEquals(
            "https://example.com/feed.xml",
            DeepLinkParser.normalizeFeedDeepLink("PODCAST://example.com/feed.xml"),
        )
        assertEquals(
            "https://example.com/itpc.xml",
            DeepLinkParser.normalizeFeedDeepLink("ItPc:example.com/itpc.xml"),
        )
        assertEquals(
            "https://example.com/rss?a=1&b=2",
            DeepLinkParser.normalizeFeedDeepLink("  FeEd:example.com/rss?a=1&b=2  "),
        )
    }

    @Test
    fun normalizeFeedDeepLink_handlesNestedHttpAndHttpsIncludingSingleSlashTypo() {
        assertEquals(
            "https://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("feed:https://example.com/rss"),
        )
        assertEquals(
            "http://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("pcast://http://example.com/rss"),
        )
        assertEquals(
            "http://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("pcast://HTTP://example.com/rss"),
        )
        assertEquals(
            "https://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("pcast://https:/example.com/rss"),
        )
        assertEquals(
            "http://example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("feed:http:/example.com/rss"),
        )
        assertEquals(
            "https://user:pass@example.com/rss",
            DeepLinkParser.normalizeFeedDeepLink("pcast://user:pass@example.com/rss"),
        )
    }

    @Test
    fun normalizeFeedDeepLink_rejectsEmptyInvalidOrHostlessUrls() {
        assertNull(DeepLinkParser.normalizeFeedDeepLink(null))
        assertNull(DeepLinkParser.normalizeFeedDeepLink(""))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("   "))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast:///"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("feed://   "))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("podcast:"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://https://"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://http:///"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://nodot/rss"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("feed://localhost/rss"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("https://example.com/rss"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("freepodcast://shortcut/resume"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://bad host.com/rss"))
    }

    // --- DownloadSpeedTracker ---

    @Test
    fun downloadSpeedTracker_seedsColdStartWithInstantSpeedAndAppliesEma() {
        val tracker = DownloadSpeedTracker(alpha = 0.4)

        // First observation establishes baseline and returns 0
        assertEquals(0L, tracker.update(episodeId = 1L, bytesDownloaded = 1_000L, nowMs = 1_000L))

        // Cold start: 100 KB in 1000ms -> seeded directly to 102_400 B/s (not 0.4 * 102_400)
        assertEquals(102_400L, tracker.update(episodeId = 1L, bytesDownloaded = 103_400L, nowMs = 2_000L))

        // Subsequent tick: 200 KB in 1000ms -> 0.4 * 204_800 + 0.6 * 102_400 = 143_360
        assertEquals(143_360L, tracker.update(episodeId = 1L, bytesDownloaded = 308_200L, nowMs = 3_000L))
    }

    @Test
    fun downloadSpeedTracker_handlesZeroNegativeElapsedStallAndRetainOnly() {
        val tracker = DownloadSpeedTracker(alpha = 0.4)

        assertEquals(0L, tracker.update(episodeId = 10L, bytesDownloaded = 0L, nowMs = 1_000L))
        assertEquals(50_000L, tracker.update(episodeId = 10L, bytesDownloaded = 50_000L, nowMs = 2_000L))

        // Zero or negative elapsed time preserves previous smoothed speed
        assertEquals(50_000L, tracker.update(episodeId = 10L, bytesDownloaded = 80_000L, nowMs = 2_000L))
        assertEquals(50_000L, tracker.update(episodeId = 10L, bytesDownloaded = 90_000L, nowMs = 1_500L))

        // Stall (0 delta bytes) decays EMA: 0.4 * 0 + 0.6 * 50_000 = 30_000
        assertEquals(30_000L, tracker.update(episodeId = 10L, bytesDownloaded = 50_000L, nowMs = 3_000L))

        // Track second episode, then retain only episode 20
        assertEquals(0L, tracker.update(episodeId = 20L, bytesDownloaded = 0L, nowMs = 3_000L))
        assertEquals(10_000L, tracker.update(episodeId = 20L, bytesDownloaded = 10_000L, nowMs = 4_000L))
        tracker.retainOnly(setOf(20L))

        // Episode 10 was evicted, so next update behaves as a fresh baseline returning 0L
        assertEquals(0L, tracker.update(episodeId = 10L, bytesDownloaded = 60_000L, nowMs = 4_000L))
        // Episode 20 retained its state: 0.4 * 20_000 + 0.6 * 10_000 = 14_000
        assertEquals(14_000L, tracker.update(episodeId = 20L, bytesDownloaded = 30_000L, nowMs = 5_000L))

        tracker.clear()
        assertEquals(0L, tracker.update(episodeId = 20L, bytesDownloaded = 40_000L, nowMs = 6_000L))
    }

    // --- StudioFormatters ---

    @Test
    fun classifyCompactDateBucket_handlesTodayYesterdaySameYearOtherYearAndNewYearBoundary() {
        val utc = TimeZone.getTimeZone("UTC")
        val nowJan1 = Instant.parse("2026-01-01T00:10:00Z").toEpochMilli()

        assertEquals(CompactDateBucket.NONE, classifyCompactDateBucket(0L, nowJan1, utc))
        assertEquals(CompactDateBucket.NONE, classifyCompactDateBucket(-500L, nowJan1, utc))

        // Same UTC day
        assertEquals(
            CompactDateBucket.TODAY,
            classifyCompactDateBucket(Instant.parse("2026-01-01T00:01:00Z").toEpochMilli(), nowJan1, utc),
        )

        // Year boundary: Dec 31 of previous year is YESTERDAY on Jan 1
        assertEquals(
            CompactDateBucket.YESTERDAY,
            classifyCompactDateBucket(Instant.parse("2025-12-31T23:59:00Z").toEpochMilli(), nowJan1, utc),
        )

        // Dec 30 of previous year is OTHER_YEAR
        assertEquals(
            CompactDateBucket.OTHER_YEAR,
            classifyCompactDateBucket(Instant.parse("2025-12-30T23:59:00Z").toEpochMilli(), nowJan1, utc),
        )

        // Mid-year same-year vs yesterday vs other-year
        val nowMidYear = Instant.parse("2026-06-15T12:00:00Z").toEpochMilli()
        assertEquals(
            CompactDateBucket.YESTERDAY,
            classifyCompactDateBucket(Instant.parse("2026-06-14T00:01:00Z").toEpochMilli(), nowMidYear, utc),
        )
        assertEquals(
            CompactDateBucket.SAME_YEAR,
            classifyCompactDateBucket(Instant.parse("2026-02-01T12:00:00Z").toEpochMilli(), nowMidYear, utc),
        )
        assertEquals(
            CompactDateBucket.OTHER_YEAR,
            classifyCompactDateBucket(Instant.parse("2025-06-15T12:00:00Z").toEpochMilli(), nowMidYear, utc),
        )
    }

    @Test
    fun storageSpeedPercentAndDurationFormatters_formatExpectedOutputs() {
        assertEquals("0 MB", formatBytesMb(0L))
        assertEquals("0 MB", formatBytesMb(-10L))
        assertEquals("1.5 MB", formatBytesMb(1_572_864L))

        assertEquals("0 KB", formatCompactStorageSize(0L))
        assertEquals("1 KB", formatCompactStorageSize(512L))
        assertEquals("500 KB", formatCompactStorageSize(500L * 1024L))
        assertEquals("2.5 MB", formatCompactStorageSize((2.5 * 1024.0 * 1024.0).toLong()))

        assertEquals("0 KB", formatSpeedBytesPerSec(0L))
        assertEquals("1 KB", formatSpeedBytesPerSec(400L))
        assertEquals("256 KB", formatSpeedBytesPerSec(256L * 1024L))
        assertEquals("1.5 MB", formatSpeedBytesPerSec(1_572_864L))

        assertNull(computeDownloadPercent(50L, 0L))
        assertNull(computeDownloadPercent(50L, -100L))
        assertEquals(0, computeDownloadPercent(0L, 1_000L))
        assertEquals(0, computeDownloadPercent(-5L, 1_000L))
        assertEquals(50, computeDownloadPercent(500L, 1_000L))
        assertEquals(100, computeDownloadPercent(1_000L, 1_000L))
        assertEquals(100, computeDownloadPercent(1_500L, 1_000L))

        assertEquals("0m", formatCompactHoursMinutes(-10L))
        assertEquals("0m", formatCompactHoursMinutes(0L))
        assertEquals("45m", formatCompactHoursMinutes(45L))
        assertEquals("1h", formatCompactHoursMinutes(60L))
        assertEquals("1h 20m", formatCompactHoursMinutes(80L))
    }

    @Test
    fun moveListItem_movesWithinBoundsAndIgnoresInvalidIndices() {
        val items = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), moveListItem(items, 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), moveListItem(items, 3, 0))
        assertEquals(items, moveListItem(items, 1, 1))
        assertEquals(items, moveListItem(items, -1, 2))
        assertEquals(items, moveListItem(items, 1, 99))
        assertEquals(emptyList<String>(), moveListItem(emptyList<String>(), 0, 0))
    }

    @Test
    fun computeGridSwap_handlesStandardMovesOutOfBoundsAndPartialLastRow() {
        // 3 columns, 5 items:
        // [0, 1, 2]
        // [3, 4]
        assertEquals(
            GridSwapResult(targetIndex = 1, colStep = 1, rowStep = 0),
            computeGridSwap(currentIndex = 0, itemCount = 5, columns = 3, colDelta = 1, rowDelta = 0),
        )
        assertEquals(
            GridSwapResult(targetIndex = 3, colStep = 0, rowStep = 1),
            computeGridSwap(currentIndex = 0, itemCount = 5, columns = 3, colDelta = 0, rowDelta = 1),
        )

        // Partial last row: moving down from index 2 (row 0, col 2) lands on index 4 (row 1, col 1),
        // so colStep must be -1 (NOT 0) to prevent horizontal drag-offset jump.
        assertEquals(
            GridSwapResult(targetIndex = 4, colStep = -1, rowStep = 1),
            computeGridSwap(currentIndex = 2, itemCount = 5, columns = 3, colDelta = 0, rowDelta = 1),
        )

        // Moving right from the last item (index 4) clamps to itself -> null
        assertNull(computeGridSwap(currentIndex = 4, itemCount = 5, columns = 3, colDelta = 1, rowDelta = 0))
        // Moving down from the last row -> null
        assertNull(computeGridSwap(currentIndex = 4, itemCount = 5, columns = 3, colDelta = 0, rowDelta = 1))
        // Moving left from index 0 -> null
        assertNull(computeGridSwap(currentIndex = 0, itemCount = 5, columns = 3, colDelta = -1, rowDelta = 0))
        // Zero delta or invalid inputs -> null
        assertNull(computeGridSwap(currentIndex = 1, itemCount = 5, columns = 3, colDelta = 0, rowDelta = 0))
        assertNull(computeGridSwap(currentIndex = 0, itemCount = 1, columns = 3, colDelta = 1, rowDelta = 0))
        assertNull(computeGridSwap(currentIndex = 5, itemCount = 5, columns = 3, colDelta = -1, rowDelta = 0))
        assertNull(computeGridSwap(currentIndex = 0, itemCount = 5, columns = 0, colDelta = 1, rowDelta = 0))
    }
}
