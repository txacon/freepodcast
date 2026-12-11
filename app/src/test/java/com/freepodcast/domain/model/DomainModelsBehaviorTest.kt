package com.freepodcast.domain.model

import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem
import com.freepodcast.data.local.db.dao.EpisodeSummary
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.ContentLanguageFilter
import com.freepodcast.data.repository.EpisodeChapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DomainModelsBehaviorTest {

    // --- ChapterTimeline ---

    @Test
    fun chapterTimeline_emptyBehavior() {
        val empty = ChapterTimeline.from(emptyList())
        assertSame(ChapterTimeline.EMPTY, empty)
        assertTrue(empty.isEmpty)
        assertEquals(0, empty.size)
        assertEquals(-1, empty.indexAt(0L))
        assertEquals(-1, empty.indexAt(5_000L))
        assertNull(empty.currentAt(0L))
        assertNull(empty.nextAfter(0L))
        assertNull(empty.previousBefore(0L))
        assertNull(empty.previousBefore(10_000L))
    }

    @Test
    fun chapterTimeline_normalizesUnsortedInputAndAvoidsCopyWhenSorted() {
        val sortedInput = listOf(
            EpisodeChapter(0L, "Intro"),
            EpisodeChapter(10_000L, "Part 1"),
            EpisodeChapter(20_000L, "Part 2"),
        )
        val timelineFromSorted = ChapterTimeline.from(sortedInput)
        assertSame(sortedInput, timelineFromSorted.chapters)

        val unsortedInput = listOf(
            EpisodeChapter(20_000L, "Part 2"),
            EpisodeChapter(0L, "Intro"),
            EpisodeChapter(10_000L, "Part 1"),
        )
        val timelineFromUnsorted = ChapterTimeline.from(unsortedInput)
        assertEquals(sortedInput, timelineFromUnsorted.chapters)
        assertEquals(timelineFromSorted, timelineFromUnsorted)
        assertEquals(timelineFromSorted.hashCode(), timelineFromUnsorted.hashCode())
    }

    @Test
    fun chapterTimeline_binarySearchIndexAtAndCurrentAtBoundaries() {
        val chapters = listOf(
            EpisodeChapter(1_000L, "Ch 1"),
            EpisodeChapter(5_000L, "Ch 2"),
            EpisodeChapter(10_000L, "Ch 3"),
        )
        val timeline = ChapterTimeline.from(chapters)

        // Before first chapter
        assertEquals(-1, timeline.indexAt(0L))
        assertEquals(-1, timeline.indexAt(999L))
        assertNull(timeline.currentAt(999L))

        // Exact boundary == startMs
        assertEquals(0, timeline.indexAt(1_000L))
        assertEquals("Ch 1", timeline.currentAt(1_000L)?.title)
        assertEquals(1, timeline.indexAt(5_000L))
        assertEquals("Ch 2", timeline.currentAt(5_000L)?.title)
        assertEquals(2, timeline.indexAt(10_000L))
        assertEquals("Ch 3", timeline.currentAt(10_000L)?.title)

        // Mid-chapter
        assertEquals(0, timeline.indexAt(4_999L))
        assertEquals(1, timeline.indexAt(7_500L))

        // Past last chapter
        assertEquals(2, timeline.indexAt(999_999L))
        assertEquals("Ch 3", timeline.currentAt(999_999L)?.title)
    }

    @Test
    fun chapterTimeline_duplicateStartTimestampsReturnsLargestMatchingIndex() {
        val chapters = listOf(
            EpisodeChapter(0L, "Intro"),
            EpisodeChapter(5_000L, "Dup A"),
            EpisodeChapter(5_000L, "Dup B"),
            EpisodeChapter(5_000L, "Dup C"),
            EpisodeChapter(12_000L, "Outro"),
        )
        val timeline = ChapterTimeline.from(chapters)

        assertEquals(3, timeline.indexAt(5_000L))
        assertEquals("Dup C", timeline.currentAt(5_000L)?.title)
        assertEquals(3, timeline.indexAt(8_000L))
        assertEquals("Outro", timeline.nextAfter(5_000L)?.title)
        assertEquals(4, timeline.indexAt(12_000L))
        assertNull(timeline.nextAfter(12_000L))
    }

    @Test
    fun chapterTimeline_large200ChapterAudiobookBinarySearchParity() {
        val chapters = (0 until 200).map { i ->
            EpisodeChapter(startMs = i * 30_000L, title = "Chapter ${i + 1}")
        }
        val timeline = ChapterTimeline.from(chapters)
        assertEquals(200, timeline.size)

        val probePositions = listOf(-10L, 0L, 15_000L, 30_000L, 30_001L, 3_000_000L, 5_970_000L, 9_999_999L)
        for (pos in probePositions) {
            val expected = chapters.indexOfLast { it.startMs <= pos }
            assertEquals("Mismatch at positionMs=$pos", expected, timeline.indexAt(pos))
        }
        for (i in 0 until 200) {
            val start = i * 30_000L
            assertEquals(i, timeline.indexAt(start))
            assertEquals(i, timeline.indexAt(start + 29_999L))
        }
    }

    @Test
    fun chapterTimeline_nextAfterAndPreviousBeforeNavigation() {
        val ch0 = EpisodeChapter(1_000L, "Ch 0")
        val ch1 = EpisodeChapter(10_000L, "Ch 1")
        val ch2 = EpisodeChapter(25_000L, "Ch 2")
        val timeline = ChapterTimeline.from(listOf(ch0, ch1, ch2))

        // Before first chapter
        assertEquals(ch0, timeline.nextAfter(500L))
        assertNull(timeline.previousBefore(500L))

        // Inside Ch 0: within threshold -> null; past threshold -> restart Ch 0
        assertEquals(ch1, timeline.nextAfter(1_000L))
        assertNull(timeline.previousBefore(1_000L))
        assertNull(timeline.previousBefore(4_000L)) // elapsed == 3_000ms == threshold
        assertEquals(ch0, timeline.previousBefore(4_001L)) // elapsed > threshold -> restart Ch 0

        // Inside Ch 1: within threshold -> Ch 0; past threshold -> restart Ch 1
        assertEquals(ch2, timeline.nextAfter(12_000L))
        assertEquals(ch0, timeline.previousBefore(10_000L))
        assertEquals(ch0, timeline.previousBefore(13_000L))
        assertEquals(ch1, timeline.previousBefore(13_001L))

        // Inside Ch 2 (last chapter)
        assertNull(timeline.nextAfter(25_000L))
        assertNull(timeline.nextAfter(99_000L))
        assertEquals(ch1, timeline.previousBefore(26_500L))
        assertEquals(ch2, timeline.previousBefore(30_000L))

        // Custom restart threshold
        assertEquals(ch1, timeline.previousBefore(26_500L, restartThresholdMs = 2_000L))
        assertEquals(ch2, timeline.previousBefore(26_500L, restartThresholdMs = 1_000L))
    }

    // --- DownloadedLibrary ---

    @Test
    fun downloadedLibrary_emptyAndPopulatedIndexingTotalBytesAndEquality() {
        val empty = DownloadedLibrary.EMPTY
        assertTrue(empty.isEmpty)
        assertEquals(0, empty.size)
        assertEquals(0L, empty.totalBytes)
        assertTrue(empty.episodeIds.isEmpty())
        assertFalse(1L in empty)
        assertNull(empty[1L])

        val item1 = downloadItem(episodeId = 101L, bytesTotal = 1_500L, downloadedAt = 300L)
        val item2 = downloadItem(episodeId = 202L, bytesTotal = -50L, downloadedAt = 200L)
        val item3 = downloadItem(episodeId = 303L, bytesTotal = 0L, downloadedAt = 100L)
        val item4 = downloadItem(episodeId = 404L, bytesTotal = 2_500L, downloadedAt = 50L)

        val library = DownloadedLibrary(listOf(item1, item2, item3, item4))
        assertFalse(library.isEmpty)
        assertEquals(4, library.size)
        // Preserves Room order
        assertEquals(listOf(101L, 202L, 303L, 404L), library.items.map { it.episode.id })
        // O(1) lookup and episodeIds parity
        assertEquals(setOf(101L, 202L, 303L, 404L), library.episodeIds)
        assertTrue(101L in library)
        assertTrue(202L in library)
        assertFalse(999L in library)
        assertEquals(item1, library[101L])
        assertEquals(item4, library[404L])
        assertNull(library[999L])
        // Negative bytes clamped to 0L
        assertEquals(4_000L, library.totalBytes)

        // Equality / hashCode based on items
        val same = DownloadedLibrary(listOf(item1, item2, item3, item4))
        val reordered = DownloadedLibrary(listOf(item4, item1, item2, item3))
        assertEquals(library, same)
        assertEquals(library.hashCode(), same.hashCode())
        assertNotEquals(library, reordered)
    }

    // --- SubscriptionCatalog ---

    @Test
    fun subscriptionCatalog_emptyAndPrecomputedSummaryProperties() {
        val empty = SubscriptionCatalog.EMPTY
        assertTrue(empty.isEmpty)
        assertEquals(0, empty.size)
        assertFalse(empty.hasPodcasts)
        assertEquals(0, empty.privatePodcastCount)
        assertTrue(empty.subscribedFeedUrls.isEmpty())
        assertNull(empty.findById(1L))
        assertTrue(empty.reorderSnapshot(listOf(1L, 2L)).isEmpty())

        val publicPodcast = subscription(
            id = 1L,
            sourceType = SourceType.PODCAST,
            title = "Public Pod",
            feedUrl = "https://example.com/public.xml",
            isPrivate = false,
        )
        val privatePodcast1 = subscription(
            id = 2L,
            sourceType = SourceType.PODCAST,
            title = "Private Pod 1",
            feedUrl = "https://example.com/priv1.xml",
            isPrivate = true,
        )
        val privatePodcast2 = subscription(
            id = 3L,
            sourceType = SourceType.PODCAST,
            title = "Private Pod 2",
            feedUrl = "https://example.com/priv2.xml",
            isPrivate = true,
        )
        val privateRadio = subscription(
            id = 4L,
            sourceType = SourceType.RADIO,
            title = "Private Radio",
            feedUrl = "https://example.com/radio.pls",
            isPrivate = true,
        )
        val audiobook = subscription(
            id = 5L,
            sourceType = SourceType.AUDIOBOOK,
            title = "Audiobook",
            feedUrl = "https://example.com/book.xml",
            isPrivate = false,
        )

        val catalog = SubscriptionCatalog(
            listOf(publicPodcast, privatePodcast1, privatePodcast2, privateRadio, audiobook),
        )
        assertEquals(5, catalog.size)
        assertTrue(catalog.hasPodcasts)
        // Excludes private radios, counts only private podcasts
        assertEquals(2, catalog.privatePodcastCount)
        assertEquals(
            setOf(
                "https://example.com/public.xml",
                "https://example.com/priv1.xml",
                "https://example.com/priv2.xml",
                "https://example.com/radio.pls",
                "https://example.com/book.xml",
            ),
            catalog.subscribedFeedUrls,
        )
        assertEquals(privatePodcast1, catalog.findById(2L))
        assertNull(catalog.findById(999L))

        val radioOnlyCatalog = SubscriptionCatalog(listOf(privateRadio))
        assertFalse(radioOnlyCatalog.hasPodcasts)
        assertEquals(0, radioOnlyCatalog.privatePodcastCount)
    }

    @Test
    fun subscriptionCatalog_allFilterAndSortModes() {
        val radioZ = subscription(
            id = 1L,
            sourceType = SourceType.RADIO,
            title = "Zeta Radio",
            feedUrl = "https://example.com/r1",
            isFavorite = false,
            customOrder = 3,
            createdAt = 100L,
        )
        val podB = subscription(
            id = 2L,
            sourceType = SourceType.PODCAST,
            title = "beta Pod",
            feedUrl = "https://example.com/p1",
            isFavorite = true,
            customOrder = 2,
            createdAt = 400L,
        )
        val bookA = subscription(
            id = 3L,
            sourceType = SourceType.AUDIOBOOK,
            title = "Alpha Book",
            feedUrl = "https://example.com/a1",
            isFavorite = true,
            customOrder = 1,
            createdAt = 200L,
        )
        val podC = subscription(
            id = 4L,
            sourceType = SourceType.PODCAST,
            title = "Charlie Pod",
            feedUrl = "https://example.com/p2",
            isFavorite = false,
            customOrder = 0,
            createdAt = 300L,
        )

        // Incoming Room order (simulating custom_order ASC, title ASC)
        val incoming = listOf(podC, bookA, podB, radioZ)
        val catalog = SubscriptionCatalog(incoming)

        // 5 SubscriptionFilter modes with CUSTOM sort (preserves incoming order)
        assertEquals(
            listOf(4L, 3L, 2L, 1L),
            catalog.view(SubscriptionFilter.ALL, HomeSortMode.CUSTOM, Locale.US).map { it.id },
        )
        assertEquals(
            listOf(3L, 2L),
            catalog.view(SubscriptionFilter.FAVORITES, HomeSortMode.CUSTOM, Locale.US).map { it.id },
        )
        assertEquals(
            listOf(1L),
            catalog.view(SubscriptionFilter.RADIOS, HomeSortMode.CUSTOM, Locale.US).map { it.id },
        )
        assertEquals(
            listOf(4L, 2L),
            catalog.view(SubscriptionFilter.PODCASTS, HomeSortMode.CUSTOM, Locale.US).map { it.id },
        )
        assertEquals(
            listOf(3L),
            catalog.view(SubscriptionFilter.AUDIOBOOKS, HomeSortMode.CUSTOM, Locale.US).map { it.id },
        )

        // ALPHABETICAL (case-insensitive using provided locale)
        assertEquals(
            listOf(3L, 2L, 4L, 1L), // Alpha Book, beta Pod, Charlie Pod, Zeta Radio
            catalog.view(SubscriptionFilter.ALL, HomeSortMode.ALPHABETICAL, Locale.US).map { it.id },
        )

        // FAVORITES_FIRST (isFavorite DESC, customOrder ASC, title ASC)
        // Favorites: bookA (customOrder=1), podB (customOrder=2)
        // Non-favorites: podC (customOrder=0), radioZ (customOrder=3)
        assertEquals(
            listOf(3L, 2L, 4L, 1L),
            catalog.view(SubscriptionFilter.ALL, HomeSortMode.FAVORITES_FIRST, Locale.US).map { it.id },
        )

        // Tie-break on same isFavorite & customOrder uses lowercase title
        val tie1 = subscription(10L, SourceType.PODCAST, "zeta", "https://e/1", isFavorite = false, customOrder = 5)
        val tie2 = subscription(11L, SourceType.PODCAST, "Alpha", "https://e/2", isFavorite = false, customOrder = 5)
        val tieCatalog = SubscriptionCatalog(listOf(tie1, tie2))
        assertEquals(
            listOf(11L, 10L),
            tieCatalog.view(SubscriptionFilter.ALL, HomeSortMode.FAVORITES_FIRST, Locale.US).map { it.id },
        )

        // RECENTLY_ADDED (createdAt DESC)
        assertEquals(
            listOf(2L, 4L, 3L, 1L), // 400, 300, 200, 100
            catalog.view(SubscriptionFilter.ALL, HomeSortMode.RECENTLY_ADDED, Locale.US).map { it.id },
        )
    }

    @Test
    fun subscriptionCatalog_reorderSnapshotPreservesRetainedDropsRemovedAndAppendsNew() {
        val s1 = subscription(1L, SourceType.PODCAST, "One", "https://e/1")
        val s2 = subscription(2L, SourceType.PODCAST, "Two", "https://e/2")
        val s3 = subscription(3L, SourceType.PODCAST, "Three", "https://e/3")
        val s4 = subscription(4L, SourceType.PODCAST, "Four", "https://e/4")
        val catalog = SubscriptionCatalog(listOf(s1, s2, s3, s4))

        // User order has [3, 999 (removed), 1, 3 (duplicate)], while 2 and 4 are newly added
        val reordered = catalog.reorderSnapshot(listOf(3L, 999L, 1L, 3L))
        assertEquals(listOf(3L, 1L, 2L, 4L), reordered.map { it.id })

        // Empty currentOrderIds returns all
        assertEquals(listOf(1L, 2L, 3L, 4L), catalog.reorderSnapshot(emptyList()).map { it.id })

        // Equality / hashCode based on all
        assertEquals(catalog, SubscriptionCatalog(listOf(s1, s2, s3, s4)))
        assertNotEquals(catalog, SubscriptionCatalog(listOf(s4, s3, s2, s1)))
    }

    // --- ContentLanguageFilter.optionFor ---

    @Test
    fun contentLanguageFilter_optionForHandlesCaseWhitespaceNullAndUnknown() {
        assertEquals("es", ContentLanguageFilter.optionFor("es")?.code)
        assertEquals("es", ContentLanguageFilter.optionFor("ES")?.code)
        assertEquals("ja", ContentLanguageFilter.optionFor("  Ja  ")?.code)
        assertEquals("ar", ContentLanguageFilter.optionFor("\tar\n")?.code)

        assertNull(ContentLanguageFilter.optionFor(null))
        assertNull(ContentLanguageFilter.optionFor(""))
        assertNull(ContentLanguageFilter.optionFor("   "))
        assertNull(ContentLanguageFilter.optionFor("xx"))
        assertNull(ContentLanguageFilter.optionFor("ru"))
        assertNull(ContentLanguageFilter.optionFor("es-ES"))
    }

    // --- Fixtures ---

    private fun downloadItem(
        episodeId: Long,
        bytesTotal: Long,
        downloadedAt: Long?,
    ): DownloadedEpisodeItem = DownloadedEpisodeItem(
        episode = EpisodeSummary(
            id = episodeId,
            subscriptionId = 1L,
            title = "Episode $episodeId",
            audioUrl = "https://example.com/$episodeId.mp3",
            durationMs = 600_000L,
            publishedAt = 1_000L,
            artworkUrl = null,
            playbackPositionMs = 0L,
            isPlayed = false,
        ),
        showTitle = "Show",
        localFileUri = "file:///downloads/$episodeId.mp3",
        bytesTotal = bytesTotal,
        downloadedAt = downloadedAt,
    )

    private fun subscription(
        id: Long,
        sourceType: SourceType,
        title: String,
        feedUrl: String,
        isFavorite: Boolean = false,
        customOrder: Int = 0,
        isPrivate: Boolean = false,
        createdAt: Long = 0L,
    ): SubscriptionEntity = SubscriptionEntity(
        id = id,
        sourceType = sourceType,
        title = title,
        feedUrl = feedUrl,
        isFavorite = isFavorite,
        customOrder = customOrder,
        isPrivate = isPrivate,
        createdAt = createdAt,
    )
}
