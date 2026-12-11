package com.freepodcast.data.remote.directory

import com.freepodcast.core.settings.AppSettings
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentLanguageFilterTest {

    @Test
    fun supportedLanguages_containsExpectedTwelveCodes() {
        val codes = ContentLanguageFilter.SUPPORTED_LANGUAGES.map { it.code }
        assertEquals(
            listOf("es", "en", "pt", "fr", "de", "it", "pl", "tr", "id", "hi", "ja", "ar"),
            codes,
        )
    }

    @Test
    fun normalizeLanguageCode_normalizesAliasesBcp47NativeAndGenericIsoCodes() {
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("Spanish"))
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("Español"))
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("spa"))
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("es-ES"))
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("es_MX"))
        assertEquals("es", ContentLanguageFilter.normalizeLanguageCode("es"))

        assertEquals("en", ContentLanguageFilter.normalizeLanguageCode("English"))
        assertEquals("en", ContentLanguageFilter.normalizeLanguageCode("en-US"))
        assertEquals("pt", ContentLanguageFilter.normalizeLanguageCode("Português"))
        assertEquals("fr", ContentLanguageFilter.normalizeLanguageCode("Français"))
        assertEquals("de", ContentLanguageFilter.normalizeLanguageCode("Deutsch"))
        assertEquals("it", ContentLanguageFilter.normalizeLanguageCode("Italiano"))
        assertEquals("pl", ContentLanguageFilter.normalizeLanguageCode("Polski"))
        assertEquals("tr", ContentLanguageFilter.normalizeLanguageCode("Türkçe"))
        assertEquals("id", ContentLanguageFilter.normalizeLanguageCode("Indonesian"))
        assertEquals("hi", ContentLanguageFilter.normalizeLanguageCode("हिन्दी"))
        assertEquals("ja", ContentLanguageFilter.normalizeLanguageCode("日本語"))
        assertEquals("ar", ContentLanguageFilter.normalizeLanguageCode("العربية"))

        // Generic non-supported ISO codes for accurate mismatch rejection
        assertEquals("ru", ContentLanguageFilter.normalizeLanguageCode("Russian"))
        assertEquals("ru", ContentLanguageFilter.normalizeLanguageCode("ru-RU"))
        assertEquals("zh", ContentLanguageFilter.normalizeLanguageCode("Chinese"))
        assertEquals("ko", ContentLanguageFilter.normalizeLanguageCode("kor"))
        assertEquals("nl", ContentLanguageFilter.normalizeLanguageCode("Dutch"))
        assertEquals("sv", ContentLanguageFilter.normalizeLanguageCode("swedish"))

        // Blank / unknown values
        assertNull(ContentLanguageFilter.normalizeLanguageCode(null))
        assertNull(ContentLanguageFilter.normalizeLanguageCode("   "))
        assertNull(ContentLanguageFilter.normalizeLanguageCode("und"))
        assertNull(ContentLanguageFilter.normalizeLanguageCode("unknown"))
    }

    @Test
    fun detectTitleScript_identifiesDominantScriptAndIgnoresNumbers() {
        assertEquals(ScriptFamily.LATIN, ContentLanguageFilter.detectTitleScript("Radio Nacional"))
        assertEquals(ScriptFamily.CYRILLIC, ContentLanguageFilter.detectTitleScript("Новости дня FM"))
        assertEquals(ScriptFamily.ARABIC, ContentLanguageFilter.detectTitleScript("أخبار العالم"))
        assertEquals(ScriptFamily.DEVANAGARI, ContentLanguageFilter.detectTitleScript("हिन्दी समाचार"))
        assertEquals(ScriptFamily.CJK_JAPANESE, ContentLanguageFilter.detectTitleScript("日本語のラジオ"))
        assertEquals(ScriptFamily.LATIN, ContentLanguageFilter.detectTitleScript("101.5 FM"))
        assertNull(ContentLanguageFilter.detectTitleScript("101.5"))
        assertNull(ContentLanguageFilter.detectTitleScript(""))
    }

    @Test
    fun matchesContentLanguages_filtersWrongLanguageAndNonMatchingScripts() {
        val esEn = setOf("es", "en")

        // Empty allowedCodes disables filtering
        assertTrue(ContentLanguageFilter.matchesContentLanguages("ru", "Новости", emptySet()))

        // Matching declared language passes
        assertTrue(ContentLanguageFilter.matchesContentLanguages("Spanish", "Historia", esEn))
        assertTrue(ContentLanguageFilter.matchesContentLanguages("en-GB", "Daily Tech", esEn))
        assertTrue(ContentLanguageFilter.matchesContentLanguages("spanish, english", "Bilingual FM", esEn))

        // Wrong declared language is dropped
        assertFalse(ContentLanguageFilter.matchesContentLanguages("ru", "Radio Moscow", esEn))
        assertFalse(ContentLanguageFilter.matchesContentLanguages("French", "Le Journal", esEn))
        assertFalse(ContentLanguageFilter.matchesContentLanguages("zh-CN", "Beijing Talk", esEn))

        // Unknown declared language with non-Latin script is dropped when not in allowedCodes
        assertFalse(ContentLanguageFilter.matchesContentLanguages("", "Новости России", esEn))
        assertFalse(ContentLanguageFilter.matchesContentLanguages(null, "أخبار اليوم", esEn))
        assertFalse(ContentLanguageFilter.matchesContentLanguages("", "日本語ニュース", esEn))
        assertFalse(ContentLanguageFilter.matchesContentLanguages("", "हिन्दी कहानियाँ", esEn))

        // Non-Latin scripts pass when the matching language is selected
        assertTrue(ContentLanguageFilter.matchesContentLanguages("", "أخبار اليوم", setOf("ar")))
        assertTrue(ContentLanguageFilter.matchesContentLanguages("", "हिन्दी कहानियाँ", setOf("hi")))
        assertTrue(ContentLanguageFilter.matchesContentLanguages("", "日本語ニュース", setOf("ja")))
        assertTrue(ContentLanguageFilter.matchesContentLanguages("", "Новости России", setOf("ru")))

        // Unknown declared language with Latin script obeys allowUnknownLanguage
        assertTrue(ContentLanguageFilter.matchesContentLanguages("", "Mystery Show", esEn, allowUnknownLanguage = true))
        assertFalse(ContentLanguageFilter.matchesContentLanguages("", "Mystery Show", esEn, allowUnknownLanguage = false))
    }

    @Test
    fun isExplicitLanguageMatch_checksNormalizedDeclaredLanguage() {
        assertFalse(ContentLanguageFilter.isExplicitLanguageMatch("Spanish", emptySet()))
        assertFalse(ContentLanguageFilter.isExplicitLanguageMatch("", setOf("es")))
        assertTrue(ContentLanguageFilter.isExplicitLanguageMatch("Spanish", setOf("es", "en")))
        assertTrue(ContentLanguageFilter.isExplicitLanguageMatch("es-AR", setOf("es")))
        assertFalse(ContentLanguageFilter.isExplicitLanguageMatch("fr", setOf("es", "en")))
    }

    @Test
    fun buildArchiveLanguageClause_buildsCompactLuceneClause() {
        assertNull(ContentLanguageFilter.buildArchiveLanguageClause(emptySet()))
        assertEquals(
            "language:(Spanish OR spa)",
            ContentLanguageFilter.buildArchiveLanguageClause(setOf("es")),
        )
        assertEquals(
            "language:(Spanish OR spa OR English OR eng)",
            ContentLanguageFilter.buildArchiveLanguageClause(linkedSetOf("es", "en")),
        )
    }

    @Test
    fun primaryStoreCountry_preservesAlignedCountryAndRemapsUnaligned() {
        // Aligned country is preserved
        assertEquals("MX", ContentLanguageFilter.primaryStoreCountry(setOf("es"), "mx"))
        assertEquals("AR", ContentLanguageFilter.primaryStoreCountry(setOf("es"), "AR"))
        assertEquals("GB", ContentLanguageFilter.primaryStoreCountry(setOf("en"), "gb"))
        assertEquals("PT", ContentLanguageFilter.primaryStoreCountry(setOf("pt"), "PT"))

        // Unaligned country maps to language default
        assertEquals("ES", ContentLanguageFilter.primaryStoreCountry(setOf("es"), "US"))
        assertEquals("FR", ContentLanguageFilter.primaryStoreCountry(setOf("fr"), "US"))
        assertEquals("DE", ContentLanguageFilter.primaryStoreCountry(setOf("de"), "ES"))
        assertEquals("IT", ContentLanguageFilter.primaryStoreCountry(setOf("it"), "US"))
        assertEquals("BR", ContentLanguageFilter.primaryStoreCountry(setOf("pt"), "US"))
        assertEquals("JP", ContentLanguageFilter.primaryStoreCountry(setOf("ja"), "US"))

        // Multiple or empty languages fall back to normalized device country
        assertEquals("US", ContentLanguageFilter.primaryStoreCountry(emptySet(), "us"))
        assertEquals("CA", ContentLanguageFilter.primaryStoreCountry(setOf("es", "en"), "ca"))
    }

    @Test
    fun primaryRadioBrowserLanguage_returnsSingleLanguageNameOnly() {
        assertNull(ContentLanguageFilter.primaryRadioBrowserLanguage(emptySet()))
        assertNull(ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("es", "en")))
        assertEquals("spanish", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("es")))
        assertEquals("english", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("en")))
        assertEquals("french", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("fr")))
        assertEquals("german", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("de")))
        assertEquals("italian", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("it")))
        assertEquals("portuguese", ContentLanguageFilter.primaryRadioBrowserLanguage(setOf("pt")))
    }

    @Test
    fun shouldQuerySomaFm_skipsNonEnglishNonMusicContexts() {
        assertTrue(ContentLanguageFilter.shouldQuerySomaFm(emptySet(), isMusicContext = false))
        assertTrue(ContentLanguageFilter.shouldQuerySomaFm(setOf("en"), isMusicContext = false))
        assertTrue(ContentLanguageFilter.shouldQuerySomaFm(setOf("es", "en"), isMusicContext = false))
        assertTrue(ContentLanguageFilter.shouldQuerySomaFm(setOf("es"), isMusicContext = true))
        assertFalse(ContentLanguageFilter.shouldQuerySomaFm(setOf("es"), isMusicContext = false))
        assertFalse(ContentLanguageFilter.shouldQuerySomaFm(setOf("fr", "de"), isMusicContext = false))
    }

    @Test
    fun mergeAndRankPodcasts_filtersWrongLanguageAndScriptAndBoostsAndMergesLanguage() {
        val candidates = listOf(
            RankedPodcastCandidate(
                item = PodcastSearchResult(
                    provider = DirectoryProvider.FYYD,
                    title = "Russian Tech",
                    subtitle = "Host",
                    artworkUrl = null,
                    feedUrl = "https://example.com/ru.xml",
                    language = "ru",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = PodcastSearchResult(
                    provider = DirectoryProvider.GPODDER,
                    title = "Новости Технологий",
                    subtitle = "Host",
                    artworkUrl = null,
                    feedUrl = "https://example.com/cyrillic.xml",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = PodcastSearchResult(
                    provider = DirectoryProvider.ITUNES,
                    title = "Unknown Lang Show",
                    subtitle = "Host",
                    artworkUrl = "https://cdn.example.com/1.jpg",
                    feedUrl = "https://example.com/unknown.xml",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedPodcastCandidate(
                item = PodcastSearchResult(
                    provider = DirectoryProvider.ITUNES,
                    title = "Historia Viva",
                    subtitle = "Autor",
                    artworkUrl = "https://cdn.example.com/2.jpg",
                    feedUrl = "https://example.com/historia.xml",
                    language = "",
                ),
                providerRank = 3,
            ),
            RankedPodcastCandidate(
                item = PodcastSearchResult(
                    provider = DirectoryProvider.FYYD,
                    title = "Historia Viva",
                    subtitle = "Autor",
                    artworkUrl = null,
                    feedUrl = "https://example.com/historia.xml",
                    language = "es",
                ),
                providerRank = 4,
            ),
        )

        val ranked = DirectoryRanker.mergeAndRankPodcasts(
            candidates = candidates,
            preferredLanguages = setOf("es"),
        )

        assertEquals(2, ranked.size)
        assertEquals("Historia Viva", ranked.first().title)
        assertEquals("es", ranked.first().language)
        assertEquals("Unknown Lang Show", ranked[1].title)

        // Unfiltered mode keeps all 4 deduplicated entries
        val unfiltered = DirectoryRanker.mergeAndRankPodcasts(candidates = candidates)
        assertEquals(4, unfiltered.size)
    }

    @Test
    fun mergeAndRankRadios_filtersWrongLanguageAndScriptAndBoostsAndMergesLanguage() {
        val candidates = listOf(
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Deutsche Welle",
                    subtitle = "MP3 · 128kbps",
                    artworkUrl = null,
                    streamUrl = "https://example.com/de.mp3",
                    codec = "MP3",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "DE",
                    language = "german",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "إذاعة الأخبار",
                    subtitle = "AAC",
                    artworkUrl = null,
                    streamUrl = "https://example.com/ar.aac",
                    codec = "AAC",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "EG",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Global Beats",
                    subtitle = "AAC · 128kbps",
                    artworkUrl = null,
                    streamUrl = "https://example.com/beats.aac",
                    codec = "AAC",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "US",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_GARDEN,
                    title = "Cadena Ser",
                    subtitle = "Madrid",
                    artworkUrl = null,
                    streamUrl = "https://example.com/ser.aac",
                    codec = "AAC",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "ES",
                    language = "",
                ),
                providerRank = 2,
            ),
            RankedRadioCandidate(
                item = RadioStationResult(
                    provider = DirectoryProvider.RADIO_BROWSER,
                    title = "Cadena Ser",
                    subtitle = "AAC · 128kbps",
                    artworkUrl = null,
                    streamUrl = "https://example.com/ser.aac",
                    codec = "AAC",
                    bitrateKbps = 128,
                    isHls = false,
                    countryCode = "ES",
                    language = "spanish",
                ),
                providerRank = 3,
            ),
        )

        val ranked = DirectoryRanker.mergeAndRankRadios(
            candidates = candidates,
            preferredLanguages = setOf("es"),
        )

        assertEquals(2, ranked.size)
        assertEquals("Cadena Ser", ranked.first().title)
        assertEquals("spanish", ranked.first().language)
        assertEquals("Global Beats", ranked[1].title)
    }

    @Test
    fun mergeAndRankAudiobooks_filtersWrongLanguageAndScriptAndBoostsPreferredLanguage() {
        val candidates = listOf(
            RankedAudiobookCandidate(
                item = AudiobookSearchResult(
                    provider = DirectoryProvider.LIBRIVOX,
                    title = "Les Misérables",
                    subtitle = "Victor Hugo",
                    artworkUrl = null,
                    feedUrl = "https://librivox.org/rss/1",
                    language = "French",
                ),
                providerRank = 0,
            ),
            RankedAudiobookCandidate(
                item = AudiobookSearchResult(
                    provider = DirectoryProvider.INTERNET_ARCHIVE,
                    title = "Война и мир",
                    subtitle = "Tolstoy",
                    artworkUrl = null,
                    feedUrl = "archive://war_peace_ru",
                    archiveIdentifier = "war_peace_ru",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedAudiobookCandidate(
                item = AudiobookSearchResult(
                    provider = DirectoryProvider.LIBRIVOX,
                    title = "Mystery Anthology",
                    subtitle = "Various",
                    artworkUrl = null,
                    feedUrl = "https://librivox.org/rss/2",
                    language = "",
                ),
                providerRank = 0,
            ),
            RankedAudiobookCandidate(
                item = AudiobookSearchResult(
                    provider = DirectoryProvider.INTERNET_ARCHIVE,
                    title = "Don Quijote",
                    subtitle = "Miguel de Cervantes",
                    artworkUrl = null,
                    feedUrl = "archive://don_quijote_es",
                    archiveIdentifier = "don_quijote_es",
                    language = "spa",
                ),
                providerRank = 4,
            ),
        )

        val ranked = DirectoryRanker.mergeAndRankAudiobooks(
            candidates = candidates,
            deviceLanguage = "en",
            preferredLanguages = setOf("es"),
        )

        assertEquals(2, ranked.size)
        assertEquals("Don Quijote", ranked.first().title)
        assertEquals("Mystery Anthology", ranked[1].title)
    }

    @Test
    fun appSettings_effectiveContentLanguages_handlesDefaultsAndAllToggle() {
        val defaultSettings = AppSettings()
        assertEquals(setOf("es"), defaultSettings.effectiveContentLanguages(defaultDeviceLang = "ES"))
        assertEquals(setOf("en"), defaultSettings.effectiveContentLanguages(defaultDeviceLang = ""))

        val explicitSettings = AppSettings(contentLanguages = setOf("es", "en"), useAllContentLanguages = false)
        assertEquals(setOf("es", "en"), explicitSettings.effectiveContentLanguages(defaultDeviceLang = "fr"))

        val allSettings = AppSettings(contentLanguages = setOf("es"), useAllContentLanguages = true)
        assertTrue(allSettings.effectiveContentLanguages(defaultDeviceLang = "es").isEmpty())
    }
}
