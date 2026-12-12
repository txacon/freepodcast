package com.freepodcast.data.remote.directory

import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.RadioAudioQuality
import com.freepodcast.domain.model.RadioQualityFilter
import com.freepodcast.domain.model.RadioQualityTier
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.domain.model.matchesQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookAndRadioQualityTest {

    @Test
    fun radioAudioQuality_normalizesCodecsAndHlsFallback() {
        assertEquals("AAC+", RadioAudioQuality.normalizeCodec(" aac+ "))
        assertEquals("AAC+", RadioAudioQuality.normalizeCodec("HE-AAC"))
        assertEquals("AAC+", RadioAudioQuality.normalizeCodec("eaac+"))
        assertEquals("AAC", RadioAudioQuality.normalizeCodec("aac"))
        assertEquals("AAC", RadioAudioQuality.normalizeCodec("m4a"))
        assertEquals("AAC", RadioAudioQuality.normalizeCodec("mp4a"))
        assertEquals("OPUS", RadioAudioQuality.normalizeCodec("opus"))
        assertEquals("FLAC", RadioAudioQuality.normalizeCodec("flac"))
        assertEquals("OGG", RadioAudioQuality.normalizeCodec("ogg"))
        assertEquals("OGG", RadioAudioQuality.normalizeCodec("vorbis"))
        assertEquals("MP3", RadioAudioQuality.normalizeCodec("mp3"))
        assertEquals("MP3", RadioAudioQuality.normalizeCodec("mpeg"))
        assertEquals("HLS", RadioAudioQuality.normalizeCodec("", isHls = true))
        assertEquals("", RadioAudioQuality.normalizeCodec("", isHls = false))
    }

    @Test
    fun radioAudioQuality_computesPerceptualEffectiveKbpsAndTiers() {
        assertEquals(320, RadioAudioQuality.effectiveQualityKbps("FLAC", 0))
        assertEquals(RadioQualityTier.LOSSLESS, RadioAudioQuality.tierFor("FLAC", 0))

        assertEquals(128, RadioAudioQuality.effectiveQualityKbps("OPUS", 64))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("OPUS", 64))
        assertEquals(192, RadioAudioQuality.effectiveQualityKbps("OPUS", 96))
        assertEquals(RadioQualityTier.HIFI, RadioAudioQuality.tierFor("OPUS", 96))

        assertEquals(128, RadioAudioQuality.effectiveQualityKbps("AAC+", 64))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("HE-AAC", 64))

        assertEquals(144, RadioAudioQuality.effectiveQualityKbps("AAC", 96))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("AAC", 96))
        assertEquals(192, RadioAudioQuality.effectiveQualityKbps("AAC", 128))
        assertEquals(RadioQualityTier.HIFI, RadioAudioQuality.tierFor("AAC", 128))

        assertEquals(129, RadioAudioQuality.effectiveQualityKbps("OGG", 96))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("OGG", 96))
        assertEquals(216, RadioAudioQuality.effectiveQualityKbps("OGG", 160))
        assertEquals(RadioQualityTier.HIFI, RadioAudioQuality.tierFor("OGG", 160))

        assertEquals(128, RadioAudioQuality.effectiveQualityKbps("MP3", 128))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("MP3", 128))
        assertEquals(192, RadioAudioQuality.effectiveQualityKbps("MP3", 192))
        assertEquals(RadioQualityTier.HIFI, RadioAudioQuality.tierFor("MP3", 192))
        assertEquals(96, RadioAudioQuality.effectiveQualityKbps("MP3", 96))
        assertEquals(RadioQualityTier.STANDARD, RadioAudioQuality.tierFor("MP3", 96))

        assertEquals(140, RadioAudioQuality.effectiveQualityKbps("", 0, isHls = true))
        assertEquals(RadioQualityTier.HQ, RadioAudioQuality.tierFor("", 0, isHls = true))
        assertEquals(0, RadioAudioQuality.effectiveQualityKbps("", 0, isHls = false))
        assertEquals(RadioQualityTier.STANDARD, RadioAudioQuality.tierFor("", 0, isHls = false))
    }

    @Test
    fun radioAudioQuality_formatsConciseBadges() {
        assertEquals("FLAC · Lossless", RadioAudioQuality.formatBadge("flac", 0))
        assertEquals("OPUS 96k · Hi-Fi", RadioAudioQuality.formatBadge("opus", 96))
        assertEquals("AAC 128k · Hi-Fi", RadioAudioQuality.formatBadge("aac", 128))
        assertEquals("AAC+ 64k · HQ", RadioAudioQuality.formatBadge("he-aac", 64))
        assertEquals("MP3 320k · Hi-Fi", RadioAudioQuality.formatBadge("mp3", 320))
        assertEquals("MP3 128k", RadioAudioQuality.formatBadge("mp3", 128))
        assertEquals("HLS · HQ", RadioAudioQuality.formatBadge("", 0, isHls = true))
        assertNull(RadioAudioQuality.formatBadge("", 0, isHls = false))
    }

    @Test
    fun radioQualityFilter_allKeepsEverythingIncludingZeroBitrateAndHls() {
        val stations = listOf(
            station(codec = "", bitrateKbps = 0, isHls = false),
            station(codec = "MP3", bitrateKbps = 64, isHls = false),
            station(codec = "AAC", bitrateKbps = 128, isHls = false),
            station(codec = "", bitrateKbps = 0, isHls = true),
        )

        assertTrue(stations.all { it.matchesQuality(RadioQualityFilter.ALL) })
    }

    @Test
    fun radioQualityFilter_hq128KeepsPerceptualHqHiFiLosslessAndHls() {
        assertTrue(station(codec = "MP3", bitrateKbps = 128, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "MP3", bitrateKbps = 0, isHls = true).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "", bitrateKbps = 0, isHls = true).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = " aac+ ", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "opus", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "opus", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "AAC", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "OGG", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertTrue(station(codec = "FLAC", bitrateKbps = 0, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))

        assertFalse(station(codec = "MP3", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertFalse(station(codec = "AAC+", bitrateKbps = 48, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertFalse(station(codec = "AAC", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
        assertFalse(station(codec = "", bitrateKbps = 0, isHls = false).matchesQuality(RadioQualityFilter.HQ_128))
    }

    @Test
    fun radioQualityFilter_hifi192KeepsPerceptualHiFiAndLossless() {
        assertTrue(station(codec = "MP3", bitrateKbps = 192, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertTrue(station(codec = "AAC", bitrateKbps = 256, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertTrue(station(codec = "AAC", bitrateKbps = 128, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertTrue(station(codec = "OPUS", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertTrue(station(codec = "OGG", bitrateKbps = 160, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertTrue(station(codec = "flac", bitrateKbps = 0, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))

        assertFalse(station(codec = "MP3", bitrateKbps = 128, isHls = true).matchesQuality(RadioQualityFilter.HIFI_192))
        assertFalse(station(codec = "AAC", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertFalse(station(codec = "OPUS", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
        assertFalse(station(codec = "OGG", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.HIFI_192))
    }

    @Test
    fun radioQualityFilter_modernCodecKeepsHlsAndModernCodecsExcludesMp3() {
        assertTrue(station(codec = "MP3", bitrateKbps = 0, isHls = true).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "AAC", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "M4A", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "AAC+", bitrateKbps = 48, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "HE-AAC", bitrateKbps = 64, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "OPUS", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "OGG", bitrateKbps = 128, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "VORBIS", bitrateKbps = 96, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertTrue(station(codec = "FLAC", bitrateKbps = 0, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))

        assertFalse(station(codec = "MP3", bitrateKbps = 320, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
        assertFalse(station(codec = "", bitrateKbps = 192, isHls = false).matchesQuality(RadioQualityFilter.MODERN_CODEC))
    }

    @Test
    fun mergeAndRankRadios_ranksPerceptuallySuperiorCodecsAbovePlainMp3128() {
        val candidates = listOf(
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station MP3 64",
                    subtitle = "MP3 64",
                    artworkUrl = "https://cdn.example.com/a.png",
                    streamUrl = "https://stream.example.com/mp3-64",
                    codec = "MP3",
                    bitrateKbps = 64,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station MP3 128",
                    subtitle = "MP3 128",
                    artworkUrl = "https://cdn.example.com/b.png",
                    streamUrl = "https://stream.example.com/mp3-128",
                    codec = "MP3",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station AAC+ 64",
                    subtitle = "AAC+ 64",
                    artworkUrl = "https://cdn.example.com/c.png",
                    streamUrl = "https://stream.example.com/aacplus-64",
                    codec = "AAC+",
                    bitrateKbps = 64,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station MP3 192",
                    subtitle = "MP3 192",
                    artworkUrl = "https://cdn.example.com/d.png",
                    streamUrl = "https://stream.example.com/mp3-192",
                    codec = "MP3",
                    bitrateKbps = 192,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station AAC 128",
                    subtitle = "AAC 128",
                    artworkUrl = "https://cdn.example.com/e.png",
                    streamUrl = "https://stream.example.com/aac-128",
                    codec = "AAC",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station Opus 96",
                    subtitle = "Opus 96",
                    artworkUrl = "https://cdn.example.com/f.png",
                    streamUrl = "https://stream.example.com/opus-96",
                    codec = "OPUS",
                    bitrateKbps = 96,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Station FLAC",
                    subtitle = "FLAC Lossless",
                    artworkUrl = "https://cdn.example.com/g.png",
                    streamUrl = "https://stream.example.com/flac",
                    codec = "FLAC",
                    bitrateKbps = 0,
                    isHls = false,
                    countryCode = "US",
                ),
                providerRank = 0,
            ),
        )

        val rankedTitles = DirectoryRanker.mergeAndRankRadios(candidates).map { it.title }
        assertEquals("Station FLAC", rankedTitles.first())
        assertTrue(rankedTitles.indexOf("Station Opus 96") < rankedTitles.indexOf("Station MP3 192"))
        assertTrue(rankedTitles.indexOf("Station AAC 128") < rankedTitles.indexOf("Station MP3 192"))
        assertTrue(rankedTitles.indexOf("Station MP3 192") < rankedTitles.indexOf("Station AAC+ 64"))
        assertTrue(rankedTitles.indexOf("Station AAC+ 64") < rankedTitles.indexOf("Station MP3 128"))
        assertTrue(rankedTitles.indexOf("Station MP3 128") < rankedTitles.indexOf("Station MP3 64"))
    }

    @Test
    fun mergeAndRankAudiobooks_deduplicatesAndPrefersLibriVoxOverArchiveAndMergesMetadata() {
        val archiveCandidate = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.INTERNET_ARCHIVE,
                title = "Pride and Prejudice",
                subtitle = "",
                artworkUrl = "https://archive.org/services/img/pride_prejudice_lv",
                feedUrl = "archive://pride_prejudice_lv",
                archiveIdentifier = "pride_prejudice_lv",
                language = "English",
                totalTime = "",
            ),
            providerRank = 0,
        )
        val libriVoxCandidate = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.LIBRIVOX,
                title = "Pride and Prejudice",
                subtitle = "Jane Austen",
                artworkUrl = null,
                feedUrl = "https://librivox.org/rss/52",
                archiveIdentifier = "pride_prejudice_lv",
                language = "",
                totalTime = "11:35:00",
            ),
            providerRank = 2,
        )

        val mergedByArchiveId = DirectoryRanker.mergeAndRankAudiobooks(
            candidates = listOf(archiveCandidate, libriVoxCandidate),
            query = "pride and prejudice",
        )
        assertEquals(1, mergedByArchiveId.size)
        val book = mergedByArchiveId.single()
        assertEquals(DirectoryProvider.LIBRIVOX, book.provider)
        assertEquals("https://librivox.org/rss/52", book.feedUrl)
        assertEquals("Jane Austen", book.subtitle)
        assertEquals("https://archive.org/services/img/pride_prejudice_lv", book.artworkUrl)
        assertEquals("English", book.language)
        assertEquals("11:35:00", book.totalTime)

        val titleAuthorArchive = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.INTERNET_ARCHIVE,
                title = "Moby-Dick!",
                subtitle = "Herman Melville",
                artworkUrl = "https://archive.org/services/img/moby_dick_alt",
                feedUrl = "archive://moby_dick_alt",
                archiveIdentifier = "moby_dick_alt",
                language = "eng",
            ),
            providerRank = 0,
        )
        val titleAuthorLibriVox = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.LIBRIVOX,
                title = "Moby Dick",
                subtitle = "Herman Melville",
                artworkUrl = null,
                feedUrl = "https://librivox.org/rss/2701",
                archiveIdentifier = null,
                language = "English",
            ),
            providerRank = 1,
        )

        val mergedByTitleAuthor = DirectoryRanker.mergeAndRankAudiobooks(
            listOf(titleAuthorArchive, titleAuthorLibriVox),
        )
        assertEquals(1, mergedByTitleAuthor.size)
        assertEquals(DirectoryProvider.LIBRIVOX, mergedByTitleAuthor.single().provider)
    }

    @Test
    fun mergeAndRankAudiobooks_boostsMatchingDeviceLanguage() {
        val englishBook = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.LIBRIVOX,
                title = "Classic Anthology",
                subtitle = "Author One",
                feedUrl = "https://librivox.org/rss/101",
                language = "English",
            ),
            providerRank = 0,
        )
        val spanishBook = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.LIBRIVOX,
                title = "Antología Clásica",
                subtitle = "Autor Dos",
                feedUrl = "https://librivox.org/rss/102",
                language = "Español",
            ),
            providerRank = 3,
        )
        val spaCodeBook = RankedAudiobookCandidate(
            item = audiobook(
                provider = DirectoryProvider.INTERNET_ARCHIVE,
                title = "Cuentos Breves",
                subtitle = "Autor Tres",
                feedUrl = "archive://cuentos_breves",
                archiveIdentifier = "cuentos_breves",
                language = "spa",
            ),
            providerRank = 4,
        )

        val rankedEs = DirectoryRanker.mergeAndRankAudiobooks(
            candidates = listOf(englishBook, spanishBook, spaCodeBook),
            deviceLanguage = "es",
        )
        assertEquals("Antología Clásica", rankedEs.first().title)
        assertEquals("English", rankedEs.last().language)

        val rankedEn = DirectoryRanker.mergeAndRankAudiobooks(
            candidates = listOf(englishBook, spanishBook),
            deviceLanguage = "en",
        )
        assertEquals("Classic Anthology", rankedEn.first().title)
    }

    @Test
    fun buildArchiveAudiobookChapters_filtersMp3VariantsSortsNaturallyAndParsesDurations() {
        val meta = ArchiveMetadataResponse(
            metadata = ArchiveItemMetadata(
                identifier = "don_quixote_test",
                title = OkHttpFactory.json.parseToJsonElement("\"Don Quixote\""),
                creator = OkHttpFactory.json.parseToJsonElement("[\"Miguel de Cervantes\", \"Reader\"]"),
                description = OkHttpFactory.json.parseToJsonElement("\"Classic novel\""),
                language = OkHttpFactory.json.parseToJsonElement("[\"Spanish\"]"),
            ),
            files = listOf(
                ArchiveFileDto(name = "cover.jpg", format = "JPEG"),
                ArchiveFileDto(name = "._ch01.mp3", format = "AppleDouble"),
                ArchiveFileDto(name = "chapter_10.mp3", format = "VBR MP3", track = "10", length = "1:02:03", title = "Chapter Ten"),
                ArchiveFileDto(name = "chapter_10_64kb.mp3", format = "64Kbps MP3", track = "10", length = "1:02:03"),
                ArchiveFileDto(name = "chapter_2.ogg", format = "Ogg Vorbis", track = "2", length = "05:30"),
                ArchiveFileDto(name = "chapter_2_64kb.mp3", format = "64Kbps MP3", track = "2", length = "05:30"),
                ArchiveFileDto(name = "chapter_2_128kb.mp3", format = "128Kbps MP3", track = "2", length = "05:30", title = "Chapter Two"),
                ArchiveFileDto(name = "chapter 1.mp3", format = "VBR MP3", track = "1/10", length = "342.1", title = "Chapter One"),
                ArchiveFileDto(name = "only_low.mp3", format = "64Kbps MP3", track = null, length = "60"),
            ),
        )

        val feed = DirectoryRanker.buildArchiveAudiobookChapters("don_quixote_test", meta)

        assertEquals("Don Quixote", feed.title)
        assertEquals("Miguel de Cervantes", feed.author)
        assertEquals("https://archive.org/services/img/don_quixote_test", feed.artworkUrl)
        assertEquals(4, feed.episodes.size)

        assertEquals("Chapter One", feed.episodes[0].title)
        assertEquals("https://archive.org/download/don_quixote_test/chapter%201.mp3", feed.episodes[0].audioUrl)
        assertEquals(342_100L, feed.episodes[0].durationMs)

        assertEquals("Chapter Two", feed.episodes[1].title)
        assertEquals("https://archive.org/download/don_quixote_test/chapter_2_128kb.mp3", feed.episodes[1].audioUrl)
        assertEquals(330_000L, feed.episodes[1].durationMs)

        assertEquals("Chapter Ten", feed.episodes[2].title)
        assertEquals("https://archive.org/download/don_quixote_test/chapter_10.mp3", feed.episodes[2].audioUrl)
        assertEquals(3_723_000L, feed.episodes[2].durationMs)

        assertEquals("only low.mp3".removeSuffix(".mp3"), feed.episodes[3].title)
        assertEquals(60_000L, feed.episodes[3].durationMs)
    }

    @Test
    fun buildArchiveAudiobookChapters_fallsBackToOggAndM4bAndNaturalFilenameOrder() {
        val meta = ArchiveMetadataResponse(
            metadata = ArchiveItemMetadata(
                identifier = "ogg_book",
                title = OkHttpFactory.json.parseToJsonElement("\"Ogg Story\""),
            ),
            files = listOf(
                ArchiveFileDto(name = "part_10.ogg", length = "120.5"),
                ArchiveFileDto(name = "part_2.ogg", length = "02:00"),
                ArchiveFileDto(name = "part_1.ogg", length = "45"),
            ),
        )

        val feed = DirectoryRanker.buildArchiveAudiobookChapters("ogg_book", meta)
        assertEquals(
            listOf(
                "https://archive.org/download/ogg_book/part_1.ogg",
                "https://archive.org/download/ogg_book/part_2.ogg",
                "https://archive.org/download/ogg_book/part_10.ogg",
            ),
            feed.episodes.map { it.audioUrl },
        )
        assertTrue(feed.episodes.all { it.mimeType == "audio/ogg" })
    }

    @Test
    fun archiveJsonDtos_handleBothStringAndArrayCreatorAndLanguage() {
        val payload = """
            {
              "response": {
                "docs": [
                  {
                    "identifier": "book_str",
                    "title": "String Book",
                    "creator": "Single Author",
                    "language": "English",
                    "downloads": 500
                  },
                  {
                    "identifier": "book_arr",
                    "title": ["Array Book"],
                    "creator": ["First Author", "Second Author"],
                    "language": ["Spanish", "spa"],
                    "downloads": 200
                  },
                  {
                    "identifier": "book_null",
                    "title": "Null Fields",
                    "creator": null,
                    "language": null
                  }
                ]
              }
            }
        """.trimIndent()

        val decoded = OkHttpFactory.json.decodeFromString<ArchiveSearchResponse>(payload)
        val docs = decoded.response.docs
        assertEquals(3, docs.size)

        assertEquals("String Book", docs[0].title.firstArchiveString())
        assertEquals("Single Author", docs[0].creator.firstArchiveString())
        assertEquals("English", docs[0].language.firstArchiveString())

        assertEquals("Array Book", docs[1].title.firstArchiveString())
        assertEquals("First Author", docs[1].creator.firstArchiveString())
        assertEquals("Spanish", docs[1].language.firstArchiveString())

        assertEquals("", docs[2].creator.firstArchiveString())
        assertEquals("", docs[2].language.firstArchiveString())
    }

    private fun station(
        codec: String,
        bitrateKbps: Int,
        isHls: Boolean,
    ) = RadioStationResult(
        provider = DirectoryProvider.RADIO_BROWSER,
        title = "Test Station",
        subtitle = "Test",
        artworkUrl = null,
        streamUrl = "https://stream.example.com/live",
        codec = codec,
        bitrateKbps = bitrateKbps,
        isHls = isHls,
        countryCode = "US",
    )

    private fun audiobook(
        provider: DirectoryProvider,
        title: String,
        subtitle: String = "",
        artworkUrl: String? = "https://archive.org/services/img/default",
        feedUrl: String,
        archiveIdentifier: String? = null,
        language: String = "",
        totalTime: String = "",
    ) = AudiobookSearchResult(
        provider = provider,
        title = title,
        subtitle = subtitle,
        artworkUrl = artworkUrl,
        feedUrl = feedUrl,
        archiveIdentifier = archiveIdentifier,
        language = language,
        totalTime = totalTime,
    )
}
