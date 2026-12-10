package com.freepodcast.data.remote.directory

import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryRankerTest {

    @Test
    fun canonicalUrlKey_normalizesSchemeWwwTrailingSlashFragmentAndTrackingParams() {
        assertEquals(
            "example.com/feed.xml?id=42",
            DirectoryRanker.canonicalUrlKey(
                "  HTTPS://www.Example.COM/feed.xml/?id=42&utm_source=web&utm_medium=cpc&ref=share&source=app&format=rss#latest  ",
            ),
        )
        assertEquals(
            "example.com/rss",
            DirectoryRanker.canonicalUrlKey("http://www.example.com/rss/?utm_campaign=launch"),
        )
        assertEquals(
            "example.com/rss?lang=es&page=2",
            DirectoryRanker.canonicalUrlKey("https://example.com/rss?lang=es&ref=nav&page=2"),
        )
        assertEquals("", DirectoryRanker.canonicalUrlKey("   "))
        assertEquals("", DirectoryRanker.canonicalUrlKey("https://www.///"))
    }

    @Test
    fun canonicalTextKey_stripsDiacriticsPunctuationAndExtraWhitespace() {
        assertEquals(
            "musica tecnologia",
            DirectoryRanker.canonicalTextKey("Música & Tecnología!"),
        )
        assertEquals(
            "cafe resume uber zurich",
            DirectoryRanker.canonicalTextKey("  Café, Résumé — über   Zürich! "),
        )
        assertEquals("", DirectoryRanker.canonicalTextKey("   "))
    }

    @Test
    fun mergeAndRankPodcasts_deduplicatesNormalizedFeedUrls() {
        val candidates = listOf(
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.GPODDER,
                    title = "Tech Talk",
                    subtitle = "Daily Host",
                    feedUrl = "http://www.example.com/feed.xml",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.PODCAST_INDEX,
                    title = "Tech Talk",
                    subtitle = "Daily Host",
                    feedUrl = "https://example.com/feed.xml?utm_source=directory",
                ),
                providerRank = 1,
            ),
        )

        val result = DirectoryRanker.mergeAndRankPodcasts(candidates, query = "tech talk")
        assertEquals(1, result.size)
    }

    @Test
    fun mergeAndRankPodcasts_deduplicatesByTitleAndAuthorAcrossProviders() {
        val candidates = listOf(
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.ITUNES,
                    title = "The Science Hour",
                    subtitle = "Jane Doe",
                    feedUrl = "https://feeds.provider-a.com/science-hour",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.PODCAST_INDEX,
                    title = "The Science Hour!",
                    subtitle = "Jane Doe",
                    feedUrl = "https://feeds.provider-b.com/999123",
                ),
                providerRank = 2,
            ),
        )

        val result = DirectoryRanker.mergeAndRankPodcasts(candidates)
        assertEquals(1, result.size)
    }

    @Test
    fun mergeAndRankPodcasts_upgradesMissingOrLowResArtworkAndHttpFeedUrl() {
        val candidates = listOf(
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.PODCAST_INDEX,
                    title = "Open Audio",
                    subtitle = "Alex Rivera",
                    artworkUrl = "https://cdn.example.com/100x100bb.jpg",
                    feedUrl = "http://example.com/podcast.xml",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.GPODDER,
                    title = "Open Audio",
                    subtitle = "",
                    artworkUrl = "https://cdn.example.com/1000x1000bb.jpg",
                    feedUrl = "https://example.com/podcast.xml",
                ),
                providerRank = 1,
            ),
        )

        val merged = DirectoryRanker.mergeAndRankPodcasts(candidates).single()
        assertEquals("https://cdn.example.com/1000x1000bb.jpg", merged.artworkUrl)
        assertEquals("https://example.com/podcast.xml", merged.feedUrl)
        assertEquals("Alex Rivera", merged.subtitle)
    }

    @Test
    fun mergeAndRankPodcasts_multiSourceConsensusLiftsShowAboveSingleSource() {
        val singleSource = RankedPodcastCandidate(
            item = podcast(
                provider = DirectoryProvider.PODCAST_INDEX,
                title = "Solo Show",
                subtitle = "Host A",
                artworkUrl = "https://cdn.example.com/solo.jpg",
                feedUrl = "https://example.com/solo.xml",
            ),
            providerRank = 0,
        )
        val multiSourceA = RankedPodcastCandidate(
            item = podcast(
                provider = DirectoryProvider.GPODDER,
                title = "Consensus Show",
                subtitle = "Host B",
                artworkUrl = "https://cdn.example.com/consensus.jpg",
                feedUrl = "https://example.com/consensus.xml",
            ),
            providerRank = 5,
        )
        val multiSourceB = RankedPodcastCandidate(
            item = podcast(
                provider = DirectoryProvider.FYYD,
                title = "Consensus Show",
                subtitle = "Host B",
                artworkUrl = "https://cdn.example.com/consensus.jpg",
                feedUrl = "https://example.com/consensus.xml",
            ),
            providerRank = 6,
        )

        val ranked = DirectoryRanker.mergeAndRankPodcasts(
            listOf(singleSource, multiSourceA, multiSourceB),
        )
        assertEquals(2, ranked.size)
        assertEquals("Consensus Show", ranked.first().title)
    }

    @Test
    fun mergeAndRankPodcasts_exactQueryMatchOutranksSubstringMatch() {
        val substringMatch = RankedPodcastCandidate(
            item = podcast(
                provider = DirectoryProvider.PODCAST_INDEX,
                title = "Kotlinized Weekly",
                subtitle = "Dev",
                artworkUrl = "https://cdn.example.com/sub.jpg",
                feedUrl = "https://example.com/kotlinized.xml",
            ),
            providerRank = 0,
        )
        val exactMatch = RankedPodcastCandidate(
            item = podcast(
                provider = DirectoryProvider.FYYD,
                title = "Kotlin",
                subtitle = "Dev",
                artworkUrl = "https://cdn.example.com/exact.jpg",
                feedUrl = "https://example.com/kotlin.xml",
            ),
            providerRank = 4,
        )

        val ranked = DirectoryRanker.mergeAndRankPodcasts(
            candidates = listOf(substringMatch, exactMatch),
            query = "kotlin",
        )
        assertEquals(listOf("Kotlin", "Kotlinized Weekly"), ranked.map { it.title })
    }

    @Test
    fun mergeAndRankPodcasts_respectsLimit() {
        val candidates = (1..5).map { index ->
            RankedPodcastCandidate(
                item = podcast(
                    provider = DirectoryProvider.PODCAST_INDEX,
                    title = "Show $index",
                    subtitle = "Author $index",
                    feedUrl = "https://example.com/feed$index.xml",
                ),
                providerRank = index,
            )
        }

        assertEquals(3, DirectoryRanker.mergeAndRankPodcasts(candidates, limit = 3).size)
        assertTrue(DirectoryRanker.mergeAndRankPodcasts(candidates, limit = 0).isEmpty())
    }

    @Test
    fun mergeAndRankRadios_deduplicatesByStreamUrlAndStationPlusCountry() {
        val candidates = listOf(
            RankedRadioCandidate(
                item = radio(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Jazz FM",
                    streamUrl = "http://www.stream.fm/live",
                    countryCode = "GB",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = radio(
                    provider = DirectoryProvider.RADIO_GARDEN,
                    title = "Jazz FM London",
                    streamUrl = "https://stream.fm/live?utm_source=garden",
                    countryCode = "GB",
                ),
                providerRank = 1,
            ),
            RankedRadioCandidate(
                item = radio(
                    provider = DirectoryProvider.RADIO_GARDEN,
                    title = "Jazz FM!",
                    streamUrl = "https://alt.stream.fm/aac",
                    countryCode = "gb",
                ),
                providerRank = 2,
            ),
            RankedRadioCandidate(
                item = radio(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Jazz FM",
                    streamUrl = "https://us.stream.fm/live",
                    countryCode = "US",
                ),
                providerRank = 3,
            ),
        )

        val result = DirectoryRanker.mergeAndRankRadios(candidates)
        assertEquals(2, result.size)
        assertEquals(setOf("GB", "US"), result.map { it.countryCode.uppercase() }.toSet())
    }

    @Test
    fun mergeAndRankRadios_inheritsCodecAndBitrateFromRadioBrowserWhenMergedWithRadioGarden() {
        val radioGardenEntry = RankedRadioCandidate(
            item = radio(
                provider = DirectoryProvider.RADIO_GARDEN,
                title = "KEXP 90.3",
                subtitle = "Seattle",
                artworkUrl = null,
                streamUrl = "https://rg.example.com/kexp",
                codec = "",
                bitrateKbps = 0,
                countryCode = "US",
            ),
            providerRank = 0,
        )
        val radioBrowserEntry = RankedRadioCandidate(
            item = radio(
                provider = DirectoryProvider.RADIO_BROWSER,
                title = "KEXP 90.3",
                subtitle = "",
                artworkUrl = "https://rb.example.com/kexp.png",
                streamUrl = "https://rb.example.com/kexp",
                codec = "AAC",
                bitrateKbps = 128,
                countryCode = "US",
            ),
            providerRank = 2,
        )

        val merged = DirectoryRanker.mergeAndRankRadios(
            listOf(radioGardenEntry, radioBrowserEntry),
        ).single()
        assertEquals("AAC", merged.codec)
        assertEquals(128, merged.bitrateKbps)
        assertEquals("Seattle", merged.subtitle)
        assertEquals("https://rb.example.com/kexp.png", merged.artworkUrl)
    }

    @Test
    fun mergeAndRankRadios_regionalAffinityBonusBoostsMatchingCountry() {
        val germanStation = RankedRadioCandidate(
            item = radio(
                provider = DirectoryProvider.RADIO_BROWSER,
                title = "Alpha Radio",
                streamUrl = "https://de.example.com/stream",
                countryCode = "DE",
            ),
            providerRank = 0,
        )
        val frenchStation = RankedRadioCandidate(
            item = radio(
                provider = DirectoryProvider.RADIO_BROWSER,
                title = "Beta Radio",
                streamUrl = "https://fr.example.com/stream",
                countryCode = "FR",
            ),
            providerRank = 0,
        )

        val rankedForFrance = DirectoryRanker.mergeAndRankRadios(
            candidates = listOf(germanStation, frenchStation),
            deviceCountryCode = "fr",
        )
        assertEquals("FR", rankedForFrance.first().countryCode)

        val rankedForGermany = DirectoryRanker.mergeAndRankRadios(
            candidates = listOf(germanStation, frenchStation),
            deviceCountryCode = "DE",
        )
        assertEquals("DE", rankedForGermany.first().countryCode)
    }

    private fun podcast(
        provider: DirectoryProvider,
        title: String,
        subtitle: String = "",
        artworkUrl: String? = "https://cdn.example.com/default.jpg",
        feedUrl: String,
    ) = PodcastSearchResult(
        provider = provider,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        feedUrl = feedUrl,
    )

    private fun radio(
        provider: DirectoryProvider = DirectoryProvider.RADIO_BROWSER,
        title: String,
        subtitle: String = "Public Radio",
        artworkUrl: String? = "https://cdn.example.com/radio.png",
        streamUrl: String,
        codec: String = "MP3",
        bitrateKbps: Int = 128,
        isHls: Boolean = false,
        countryCode: String,
    ) = RadioStationResult(
        provider = provider,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        streamUrl = streamUrl,
        codec = codec,
        bitrateKbps = bitrateKbps,
        isHls = isHls,
        countryCode = countryCode,
    )
}
