package com.freepodcast.data.remote.directory

import android.content.Context
import com.freepodcast.core.diagnostics.EmptyFeedException
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.core.security.CryptoHash
import com.freepodcast.data.remote.rss.ParsedChannelHeader
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.data.remote.rss.RssParseOptions
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioQualityFilter
import com.freepodcast.domain.model.RadioStationResult
import com.freepodcast.domain.model.matchesQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import retrofit2.Converter
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class PodcastIndexCredentials(
    val apiKey: String,
    val apiSecret: String,
)

data class UnifiedSearchResult(
    val podcasts: List<PodcastSearchResult>,
    val stations: List<RadioStationResult>,
    val audiobooks: List<AudiobookSearchResult> = emptyList(),
)

enum class SourceLoadStage {
    APPLE_PODCASTS,
    ITUNES,
    FYYD,
    GPODDER,
    RADIO_BROWSER,
    SOMAFM,
    RADIO_GARDEN,
    LIBRIVOX,
    INTERNET_ARCHIVE,
}

data class DirectoryLoadUpdate(
    val result: UnifiedSearchResult,
    val pendingSources: List<SourceLoadStage>,
    val fromCache: Boolean = false,
    val isComplete: Boolean = false,
)

/**
 * Aggregates open zero-auth Podcast & Radio directories (Apple Podcasts Top Charts, iTunes,
 * fyyd, gPodder.net, optional Podcast Index, Radio-Browser with 4-mirror failover, SomaFM,
 * and Radio Garden) with selective fan-out, TTL LRU caching, per-provider circuit breakers,
 * and deterministic ranking via [DirectoryRanker].
 */
class UnifiedDirectoryRepository(
    context: Context,
    private val podcastIndexCredentials: PodcastIndexCredentials? = null,
) {
    private val appContext = context.applicationContext
    private val sharedClient by lazy { OkHttpFactory.getClient(appContext) }
    private val converterFactory: Converter.Factory =
        OkHttpFactory.json.asConverterFactory("application/json".toMediaType())

    private val podcastCache = TtlLruCache<List<PodcastSearchResult>>(MAX_CACHE_ENTRIES, CACHE_TTL_MS)
    private val radioCache = TtlLruCache<List<RadioStationResult>>(MAX_CACHE_ENTRIES, CACHE_TTL_MS)
    private val audiobookCache = TtlLruCache<List<AudiobookSearchResult>>(MAX_CACHE_ENTRIES, CACHE_TTL_MS)
    private val circuitBreaker = ProviderCircuitBreaker()
    private val emptyFeedKeys = ConcurrentHashMap.newKeySet<String>()

    fun markFeedEmpty(feedUrl: String) {
        val key = DirectoryRanker.canonicalUrlKey(feedUrl)
        if (key.isNotEmpty()) {
            emptyFeedKeys.add(key)
        }
    }

    private fun filterOutEmptyPodcasts(podcasts: List<PodcastSearchResult>): List<PodcastSearchResult> {
        if (emptyFeedKeys.isEmpty() || podcasts.isEmpty()) return podcasts
        return podcasts.filter { DirectoryRanker.canonicalUrlKey(it.feedUrl) !in emptyFeedKeys }
    }

    @Volatile
    private var preferredMirrorIndex = 0

    private fun diskCacheFileFor(langKey: String): File {
        val suffix = if (langKey.isEmpty()) "all" else langKey.replace(',', '_')
        return File(appContext.cacheDir, "explore_catalog_cache_v2_$suffix.json")
    }

    @Volatile
    private var cachedSomaFm: TimedValue<List<RadioStationResult>>? = null

    private val itunesApi: ItunesApiService by lazy {
        createService("https://itunes.apple.com/", ItunesApiService::class.java)
    }
    private val appleChartsApi: AppleChartsApiService by lazy {
        createService("https://rss.applemarketingtools.com/", AppleChartsApiService::class.java)
    }
    private val fyydApi: FyydApiService by lazy {
        createService("https://api.fyyd.de/", FyydApiService::class.java)
    }
    private val gpodderApi: GpodderApiService by lazy {
        createService("https://gpodder.net/", GpodderApiService::class.java)
    }
    private val podcastIndexApi: PodcastIndexApiService by lazy {
        createService("https://api.podcastindex.org/", PodcastIndexApiService::class.java)
    }
    private val radioBrowserApis: List<RadioBrowserApiService> by lazy {
        RADIO_BROWSER_MIRRORS.map { baseUrl ->
            createService(baseUrl, RadioBrowserApiService::class.java)
        }
    }
    private val somaFmApi: SomaFmApiService by lazy {
        createService("https://somafm.com/", SomaFmApiService::class.java)
    }
    private val radioGardenApi: RadioGardenApiService by lazy {
        createService("https://radio.garden/", RadioGardenApiService::class.java)
    }
    private val libriVoxApi: LibriVoxApiService by lazy {
        createService("https://librivox.org/", LibriVoxApiService::class.java)
    }
    private val archiveApi: ArchiveApiService by lazy {
        createService("https://archive.org/", ArchiveApiService::class.java)
    }

    /**
     * Loads the featured catalog progressively with a 6-hour disk cache and a fast Lite tier
     * (Apple Top Charts -> iTunes fallback, Radio-Browser fastest mirror, LibriVox top audiobooks),
     * emitting updates as each section completes.
     */
    fun loadDefaultCatalogProgressive(
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
    ): Flow<DirectoryLoadUpdate> = channelFlow {
        val normalizedCountry = normalizeCountryCode(countryCode)
        val normalizedLanguage = normalizeLanguageCode(languageCode)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val langKey = languageCacheKey(normalizedPreferred)
        val effectivePodcastCountry = ContentLanguageFilter.primaryStoreCountry(
            allowedCodes = normalizedPreferred,
            deviceCountry = normalizedCountry,
        )
        val initialPending = listOf(
            SourceLoadStage.APPLE_PODCASTS,
            SourceLoadStage.RADIO_BROWSER,
            SourceLoadStage.LIBRIVOX,
        )

        var currentResult = UnifiedSearchResult(
            podcasts = emptyList(),
            stations = emptyList(),
            audiobooks = emptyList(),
        )

        val diskCached = readDiskCache(normalizedCountry, normalizedLanguage, langKey)
        if (diskCached != null) {
            val filteredDiskResult = diskCached.result.copy(
                podcasts = filterOutEmptyPodcasts(diskCached.result.podcasts),
            )
            if (diskCached.isFresh) {
                send(
                    DirectoryLoadUpdate(
                        result = filteredDiskResult,
                        pendingSources = emptyList(),
                        fromCache = true,
                        isComplete = true,
                    ),
                )
                return@channelFlow
            }
            currentResult = filteredDiskResult
            send(
                DirectoryLoadUpdate(
                    result = currentResult,
                    pendingSources = initialPending,
                    fromCache = true,
                    isComplete = false,
                ),
            )
        } else {
            send(
                DirectoryLoadUpdate(
                    result = currentResult,
                    pendingSources = initialPending,
                    fromCache = false,
                    isComplete = false,
                ),
            )
        }

        val mutex = Mutex()
        val pending = initialPending.toMutableList()
        var anyLiveUpdate = false
        val hasLangFilter = normalizedPreferred.isNotEmpty()
        val podcastFetchLimit = if (hasLangFilter) 35 else 25
        val radioFetchLimit = if (hasLangFilter) 40 else 30

        supervisorScope {
            val jobs = listOf(
                launch {
                    val podcasts = withTimeoutOrNull(FAST_PODCAST_OUTER_TIMEOUT_MS) {
                        val apple = withTimeoutOrNull(FAST_MIRROR_TIMEOUT_MS) {
                            fetchAppleTopPodcasts(
                                countryCode = effectivePodcastCountry,
                                limit = podcastFetchLimit,
                                timeoutMs = FAST_MIRROR_TIMEOUT_MS,
                            )
                        }.orEmpty()
                        if (apple.isNotEmpty()) {
                            apple
                        } else {
                            callProvider(PROVIDER_ITUNES, FAST_PODCAST_OUTER_TIMEOUT_MS) {
                                itunesApi.searchPodcasts(
                                    query = "podcast",
                                    country = effectivePodcastCountry,
                                    limit = podcastFetchLimit,
                                ).results.mapNotNull(::mapItunesDto)
                            }.orEmpty()
                        }
                    }.orEmpty()

                    val rankedPodcasts = if (podcasts.isEmpty()) {
                        emptyList()
                    } else {
                        filterOutEmptyPodcasts(
                            DirectoryRanker.mergeAndRankPodcasts(
                                candidates = podcasts.mapIndexed { idx, item ->
                                    RankedPodcastCandidate(item = item, providerRank = idx)
                                },
                                limit = 50,
                                preferredLanguages = normalizedPreferred,
                            ),
                        )
                    }

                    val update = mutex.withLock {
                        pending.remove(SourceLoadStage.APPLE_PODCASTS)
                        if (rankedPodcasts.isNotEmpty()) {
                            currentResult = currentResult.copy(podcasts = rankedPodcasts)
                            anyLiveUpdate = true
                        }
                        DirectoryLoadUpdate(
                            result = currentResult,
                            pendingSources = pending.toList(),
                            fromCache = false,
                            isComplete = pending.isEmpty(),
                        )
                    }
                    send(update)
                },
                launch {
                    val rawStations = fetchRadioBrowserFastFirstMirror(
                        timeoutMs = FAST_TIER_TIMEOUT_MS,
                    ) { api ->
                        api.getTopStations(limit = radioFetchLimit)
                    }
                    val rankedStations = if (rawStations.isEmpty()) {
                        emptyList()
                    } else {
                        DirectoryRanker.mergeAndRankRadios(
                            candidates = rawStations.mapIndexed { idx, item ->
                                RankedRadioCandidate(item = item, providerRank = idx)
                            },
                            deviceCountryCode = normalizedCountry,
                            limit = 50,
                            preferredLanguages = normalizedPreferred,
                            strictLanguageFilter = false,
                        )
                    }

                    val update = mutex.withLock {
                        pending.remove(SourceLoadStage.RADIO_BROWSER)
                        if (rankedStations.isNotEmpty()) {
                            currentResult = currentResult.copy(stations = rankedStations)
                            anyLiveUpdate = true
                        }
                        DirectoryLoadUpdate(
                            result = currentResult,
                            pendingSources = pending.toList(),
                            fromCache = false,
                            isComplete = pending.isEmpty(),
                        )
                    }
                    send(update)
                },
                launch {
                    val audiobooks = withTimeoutOrNull(FAST_TIER_TIMEOUT_MS) {
                        browseAudiobooks(
                            query = "",
                            languageCode = normalizedLanguage,
                            lite = true,
                            preferredLanguages = normalizedPreferred,
                        )
                    }.orEmpty()

                    val update = mutex.withLock {
                        pending.remove(SourceLoadStage.LIBRIVOX)
                        if (audiobooks.isNotEmpty()) {
                            currentResult = currentResult.copy(audiobooks = audiobooks)
                            anyLiveUpdate = true
                        }
                        DirectoryLoadUpdate(
                            result = currentResult,
                            pendingSources = pending.toList(),
                            fromCache = false,
                            isComplete = pending.isEmpty(),
                        )
                    }
                    send(update)
                },
            )
            jobs.joinAll()
        }

        if (anyLiveUpdate) {
            writeDiskCache(normalizedCountry, normalizedLanguage, langKey, currentResult)
        }
    }

    /**
     * Fans out a search query across all podcast, radio, and audiobook providers in parallel,
     * emitting progressive ranked updates as each source completes.
     */
    fun searchAllProgressive(
        query: String,
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
    ): Flow<DirectoryLoadUpdate> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            loadDefaultCatalogProgressive(
                countryCode = countryCode,
                languageCode = languageCode,
                preferredLanguages = preferredLanguages,
            ).collect { send(it) }
            return@channelFlow
        }

        val normalizedCountry = normalizeCountryCode(countryCode)
        val normalizedLanguage = normalizeLanguageCode(languageCode)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val langKey = languageCacheKey(normalizedPreferred)
        val effectivePodcastCountry = ContentLanguageFilter.primaryStoreCountry(
            allowedCodes = normalizedPreferred,
            deviceCountry = normalizedCountry,
        )
        val isSpokenRadio = ContentLanguageFilter.isSpokenRadioContext(query = trimmed)
        val rbLanguage = if (isSpokenRadio) {
            ContentLanguageFilter.primaryRadioBrowserLanguage(normalizedPreferred)
        } else {
            null
        }
        val shouldQuerySoma = !isSpokenRadio || ContentLanguageFilter.shouldQuerySomaFm(
            allowedCodes = normalizedPreferred,
            isMusicContext = false,
        )
        val podcastCacheKey = "search:${trimmed.lowercase(Locale.ROOT)}:$effectivePodcastCountry:$langKey"
        val radioCacheKey = "radio_search:${trimmed.lowercase(Locale.ROOT)}:$normalizedCountry:$langKey"
        val audiobookCacheKey = "audiobooks:${trimmed.lowercase(Locale.ROOT)}:$normalizedLanguage:false:$langKey"

        val cachedPodcasts = podcastCache.get(podcastCacheKey)?.let(::filterOutEmptyPodcasts)
        val cachedRadios = radioCache.get(radioCacheKey)
        val cachedAudiobooks = audiobookCache.get(audiobookCacheKey)

        val initialPending = buildList {
            if (cachedPodcasts == null) {
                add(SourceLoadStage.ITUNES)
                add(SourceLoadStage.FYYD)
                add(SourceLoadStage.GPODDER)
            }
            if (cachedRadios == null) {
                add(SourceLoadStage.RADIO_BROWSER)
                if (shouldQuerySoma) add(SourceLoadStage.SOMAFM)
                add(SourceLoadStage.RADIO_GARDEN)
            }
            if (cachedAudiobooks == null) {
                add(SourceLoadStage.LIBRIVOX)
                add(SourceLoadStage.INTERNET_ARCHIVE)
            }
        }

        var currentResult = UnifiedSearchResult(
            podcasts = cachedPodcasts.orEmpty(),
            stations = cachedRadios.orEmpty(),
            audiobooks = cachedAudiobooks.orEmpty(),
        )
        val anyFromCache = cachedPodcasts != null || cachedRadios != null || cachedAudiobooks != null
        send(
            DirectoryLoadUpdate(
                result = currentResult,
                pendingSources = initialPending,
                fromCache = anyFromCache,
                isComplete = initialPending.isEmpty(),
            ),
        )
        if (initialPending.isEmpty()) {
            return@channelFlow
        }

        val mutex = Mutex()
        val pending = initialPending.toMutableList()
        val podcastCandidates = ArrayList<RankedPodcastCandidate>()
        val radioCandidates = ArrayList<RankedRadioCandidate>()
        val audiobookCandidates = ArrayList<RankedAudiobookCandidate>()
        val hasLangFilter = normalizedPreferred.isNotEmpty()
        val podcastFetchLimit = if (hasLangFilter) 40 else 30
        val radioFetchLimit = if (hasLangFilter || isSpokenRadio) 45 else 35
        val lvFetchLimit = if (hasLangFilter) 40 else 30
        val iaFetchLimit = if (hasLangFilter) 35 else 25

        supervisorScope {
            val jobs = buildList {
                if (cachedPodcasts == null) {
                    add(
                        launch {
                            val itunesTask = async {
                                callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                                    itunesApi.searchPodcasts(
                                        query = trimmed,
                                        country = effectivePodcastCountry,
                                        limit = podcastFetchLimit,
                                    ).results.mapNotNull(::mapItunesDto)
                                }.orEmpty()
                            }
                            val podcastIndexTask = async {
                                searchPodcastIndexIfConfigured(trimmed)
                            }
                            val itunesResults = itunesTask.await()
                            val podcastIndexResults = podcastIndexTask.await()

                            val update = mutex.withLock {
                                podcastCandidates.addPodcastCandidates(podcastIndexResults)
                                podcastCandidates.addPodcastCandidates(itunesResults)
                                pending.remove(SourceLoadStage.ITUNES)
                                currentResult = currentResult.copy(
                                    podcasts = filterOutEmptyPodcasts(
                                        DirectoryRanker.mergeAndRankPodcasts(
                                            candidates = podcastCandidates,
                                            query = trimmed,
                                            limit = 50,
                                            preferredLanguages = normalizedPreferred,
                                        ),
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                    add(
                        launch {
                            val fyydResults = callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                                fyydApi.searchPodcasts(query = trimmed, limit = podcastFetchLimit)
                                    .data
                                    .mapNotNull(::mapFyydDto)
                            }.orEmpty()

                            val update = mutex.withLock {
                                podcastCandidates.addPodcastCandidates(fyydResults)
                                pending.remove(SourceLoadStage.FYYD)
                                currentResult = currentResult.copy(
                                    podcasts = filterOutEmptyPodcasts(
                                        DirectoryRanker.mergeAndRankPodcasts(
                                            candidates = podcastCandidates,
                                            query = trimmed,
                                            limit = 50,
                                            preferredLanguages = normalizedPreferred,
                                        ),
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                    add(
                        launch {
                            val gpodderResults = callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                                gpodderApi.searchPodcasts(query = trimmed)
                                    .mapNotNull(::mapGpodderDto)
                            }.orEmpty()

                            val update = mutex.withLock {
                                podcastCandidates.addPodcastCandidates(gpodderResults)
                                pending.remove(SourceLoadStage.GPODDER)
                                currentResult = currentResult.copy(
                                    podcasts = filterOutEmptyPodcasts(
                                        DirectoryRanker.mergeAndRankPodcasts(
                                            candidates = podcastCandidates,
                                            query = trimmed,
                                            limit = 50,
                                            preferredLanguages = normalizedPreferred,
                                        ),
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                }
                if (cachedRadios == null) {
                    add(
                        launch {
                            val radioBrowserResults = fetchRadioBrowserWithFailover {
                                it.searchStations(
                                    query = trimmed,
                                    language = rbLanguage,
                                    limit = radioFetchLimit,
                                )
                            }

                            val update = mutex.withLock {
                                radioCandidates.addRadioCandidates(radioBrowserResults)
                                pending.remove(SourceLoadStage.RADIO_BROWSER)
                                currentResult = currentResult.copy(
                                    stations = DirectoryRanker.mergeAndRankRadios(
                                        candidates = radioCandidates,
                                        query = trimmed,
                                        deviceCountryCode = normalizedCountry,
                                        limit = 50,
                                        preferredLanguages = normalizedPreferred,
                                        strictLanguageFilter = isSpokenRadio,
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                    if (shouldQuerySoma) {
                        add(
                            launch {
                                val somaResults = getSomaFmStations().filter { matchesStationQuery(it, trimmed) }

                                val update = mutex.withLock {
                                    radioCandidates.addRadioCandidates(somaResults)
                                    pending.remove(SourceLoadStage.SOMAFM)
                                    currentResult = currentResult.copy(
                                        stations = DirectoryRanker.mergeAndRankRadios(
                                            candidates = radioCandidates,
                                            query = trimmed,
                                            deviceCountryCode = normalizedCountry,
                                            limit = 50,
                                            preferredLanguages = normalizedPreferred,
                                            strictLanguageFilter = isSpokenRadio,
                                        ),
                                    )
                                    DirectoryLoadUpdate(
                                        result = currentResult,
                                        pendingSources = pending.toList(),
                                        fromCache = false,
                                        isComplete = pending.isEmpty(),
                                    )
                                }
                                send(update)
                            },
                        )
                    }
                    add(
                        launch {
                            val gardenResults = searchRadioGarden(trimmed)

                            val update = mutex.withLock {
                                radioCandidates.addRadioCandidates(gardenResults)
                                pending.remove(SourceLoadStage.RADIO_GARDEN)
                                currentResult = currentResult.copy(
                                    stations = DirectoryRanker.mergeAndRankRadios(
                                        candidates = radioCandidates,
                                        query = trimmed,
                                        deviceCountryCode = normalizedCountry,
                                        limit = 50,
                                        preferredLanguages = normalizedPreferred,
                                        strictLanguageFilter = isSpokenRadio,
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                }
                if (cachedAudiobooks == null) {
                    add(
                        launch {
                            val libriVoxResults = searchLibriVox(query = trimmed, limit = lvFetchLimit)

                            val update = mutex.withLock {
                                audiobookCandidates.addAudiobookCandidates(libriVoxResults)
                                pending.remove(SourceLoadStage.LIBRIVOX)
                                currentResult = currentResult.copy(
                                    audiobooks = DirectoryRanker.mergeAndRankAudiobooks(
                                        candidates = audiobookCandidates,
                                        query = trimmed,
                                        deviceLanguage = normalizedLanguage,
                                        limit = 50,
                                        preferredLanguages = normalizedPreferred,
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                    add(
                        launch {
                            val archiveResults = searchArchiveAudiobooks(
                                query = trimmed,
                                limit = iaFetchLimit,
                                preferredLanguages = normalizedPreferred,
                            )

                            val update = mutex.withLock {
                                audiobookCandidates.addAudiobookCandidates(archiveResults)
                                pending.remove(SourceLoadStage.INTERNET_ARCHIVE)
                                currentResult = currentResult.copy(
                                    audiobooks = DirectoryRanker.mergeAndRankAudiobooks(
                                        candidates = audiobookCandidates,
                                        query = trimmed,
                                        deviceLanguage = normalizedLanguage,
                                        limit = 50,
                                        preferredLanguages = normalizedPreferred,
                                    ),
                                )
                                DirectoryLoadUpdate(
                                    result = currentResult,
                                    pendingSources = pending.toList(),
                                    fromCache = false,
                                    isComplete = pending.isEmpty(),
                                )
                            }
                            send(update)
                        },
                    )
                }
            }
            jobs.joinAll()
        }

        if (cachedPodcasts == null && currentResult.podcasts.isNotEmpty()) {
            podcastCache.put(podcastCacheKey, currentResult.podcasts)
        }
        if (cachedRadios == null && currentResult.stations.isNotEmpty()) {
            radioCache.put(radioCacheKey, currentResult.stations)
        }
        if (cachedAudiobooks == null && currentResult.audiobooks.isNotEmpty()) {
            audiobookCache.put(audiobookCacheKey, currentResult.audiobooks)
        }
    }

    /**
     * Loads the featured catalog directly from live open directories (Apple Top Charts, fyyd hot,
     * gPodder toplist, Radio-Browser top stations, SomaFM channels, and LibriVox audiobooks).
     */
    suspend fun loadDefaultCatalog(
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
    ): UnifiedSearchResult = supervisorScope {
        val podcastsTask = async {
            browsePodcasts(
                categoryTag = null,
                countryCode = countryCode,
                languageCode = languageCode,
                preferredLanguages = preferredLanguages,
            )
        }
        val stationsTask = async {
            browseRadioStations(
                countryCode = null,
                tag = null,
                preferredLanguages = preferredLanguages,
            )
        }
        val audiobooksTask = async {
            browseAudiobooks(
                query = "",
                languageCode = languageCode,
                lite = true,
                preferredLanguages = preferredLanguages,
            )
        }

        UnifiedSearchResult(
            podcasts = podcastsTask.await(),
            stations = stationsTask.await(),
            audiobooks = audiobooksTask.await(),
        )
    }

    suspend fun searchAll(
        query: String,
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
    ): UnifiedSearchResult = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@coroutineScope loadDefaultCatalog(
                countryCode = countryCode,
                languageCode = languageCode,
                preferredLanguages = preferredLanguages,
            )
        }

        val podcastsDeferred = async {
            searchPodcasts(
                trimmed,
                countryCode = countryCode,
                preferredLanguages = preferredLanguages,
            )
        }
        val stationsDeferred = async {
            searchRadioStations(
                trimmed,
                deviceCountryCode = countryCode,
                preferredLanguages = preferredLanguages,
            )
        }
        val audiobooksDeferred = async {
            browseAudiobooks(
                query = trimmed,
                languageCode = languageCode,
                lite = false,
                preferredLanguages = preferredLanguages,
            )
        }

        UnifiedSearchResult(
            podcasts = podcastsDeferred.await(),
            stations = stationsDeferred.await(),
            audiobooks = audiobooksDeferred.await(),
        )
    }

    /**
     * Browses or searches public-domain audiobooks from LibriVox and Internet Archive.
     * When [lite] is true, only queries the fast LibriVox endpoint for English/unfiltered loads,
     * and adds a fast language-filtered Internet Archive query for non-English language selections.
     */
    suspend fun browseAudiobooks(
        query: String = "",
        languageCode: String? = null,
        lite: Boolean = false,
        preferredLanguages: Set<String> = emptySet(),
    ): List<AudiobookSearchResult> = supervisorScope {
        val trimmed = query.trim()
        val normalizedLanguage = normalizeLanguageCode(languageCode)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val langKey = languageCacheKey(normalizedPreferred)
        val cacheKey = "audiobooks:${trimmed.lowercase(Locale.ROOT)}:$normalizedLanguage:$lite:$langKey"
        audiobookCache.get(cacheKey)?.let { return@supervisorScope it }

        val shouldQueryArchive = !lite || (normalizedPreferred.isNotEmpty() && "en" !in normalizedPreferred)
        val hasFilter = normalizedPreferred.isNotEmpty() || trimmed.isNotEmpty()
        val lvLimit = if (lite) {
            if (normalizedPreferred.isNotEmpty()) 35 else 25
        } else {
            if (hasFilter) 40 else 30
        }
        val iaLimit = if (hasFilter) 35 else 25

        val libriVoxTask = async {
            searchLibriVox(
                query = trimmed,
                limit = lvLimit,
                timeoutMs = if (lite) FAST_TIER_TIMEOUT_MS else TIER1_TIMEOUT_MS,
            )
        }
        val archiveTask = async {
            if (!shouldQueryArchive) {
                emptyList()
            } else {
                searchArchiveAudiobooks(
                    query = trimmed,
                    limit = iaLimit,
                    timeoutMs = if (lite) FAST_TIER_TIMEOUT_MS else TIER1_TIMEOUT_MS,
                    preferredLanguages = normalizedPreferred,
                )
            }
        }

        val candidates = buildList {
            addAudiobookCandidates(libriVoxTask.await())
            addAudiobookCandidates(archiveTask.await())
        }

        val ranked = DirectoryRanker.mergeAndRankAudiobooks(
            candidates = candidates,
            query = trimmed,
            deviceLanguage = normalizedLanguage,
            limit = 50,
            preferredLanguages = normalizedPreferred,
        )
        if (ranked.isNotEmpty()) {
            audiobookCache.put(cacheKey, ranked)
        }
        ranked
    }

    suspend fun searchPodcasts(
        query: String,
        countryCode: String = Locale.getDefault().country,
        preferredLanguages: Set<String> = emptySet(),
    ): List<PodcastSearchResult> = supervisorScope {
        val trimmed = query.trim()
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        if (trimmed.isEmpty()) {
            return@supervisorScope browsePodcasts(
                categoryTag = null,
                countryCode = countryCode,
                preferredLanguages = normalizedPreferred,
            )
        }

        val normalizedCountry = normalizeCountryCode(countryCode)
        val effectivePodcastCountry = ContentLanguageFilter.primaryStoreCountry(
            allowedCodes = normalizedPreferred,
            deviceCountry = normalizedCountry,
        )
        val langKey = languageCacheKey(normalizedPreferred)
        val cacheKey = "search:${trimmed.lowercase(Locale.ROOT)}:$effectivePodcastCountry:$langKey"
        podcastCache.get(cacheKey)?.let { return@supervisorScope filterOutEmptyPodcasts(it) }

        val fetchLimit = if (normalizedPreferred.isNotEmpty()) 40 else 30

        val itunesTask = async {
            callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                itunesApi.searchPodcasts(
                    query = trimmed,
                    country = effectivePodcastCountry,
                    limit = fetchLimit,
                ).results.mapNotNull(::mapItunesDto)
            }.orEmpty()
        }

        val fyydTask = async {
            callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                fyydApi.searchPodcasts(query = trimmed, limit = fetchLimit)
                    .data
                    .mapNotNull(::mapFyydDto)
            }.orEmpty()
        }

        val gpodderTask = async {
            callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                gpodderApi.searchPodcasts(query = trimmed)
                    .mapNotNull(::mapGpodderDto)
            }.orEmpty()
        }

        val podcastIndexTask = async {
            searchPodcastIndexIfConfigured(trimmed)
        }

        val candidates = buildList {
            addPodcastCandidates(podcastIndexTask.await())
            addPodcastCandidates(itunesTask.await())
            addPodcastCandidates(fyydTask.await())
            addPodcastCandidates(gpodderTask.await())
        }

        val ranked = filterOutEmptyPodcasts(
            DirectoryRanker.mergeAndRankPodcasts(
                candidates = candidates,
                query = trimmed,
                limit = 50,
                preferredLanguages = normalizedPreferred,
            ),
        )
        if (ranked.isNotEmpty()) {
            podcastCache.put(cacheKey, ranked)
        }
        ranked
    }

    /**
     * Browses podcasts by optional [categoryTag] (`null` for top/popular, `"local"` for country/language
     * spotlight, or `"technology"`, `"news"`, `"comedy"`, `"history"`, `"science"`, `"society"`).
     */
    suspend fun browsePodcasts(
        categoryTag: String? = null,
        countryCode: String? = null,
        languageCode: String? = null,
        preferredLanguages: Set<String> = emptySet(),
    ): List<PodcastSearchResult> = supervisorScope {
        val normalizedTag = categoryTag?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val normalizedCountry = normalizeCountryCode(countryCode ?: Locale.getDefault().country)
        val normalizedLanguage = (languageCode ?: Locale.getDefault().language)
            .trim()
            .lowercase(Locale.ROOT)
            .takeIf { it.length == 2 }
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val effectivePodcastCountry = ContentLanguageFilter.primaryStoreCountry(
            allowedCodes = normalizedPreferred,
            deviceCountry = normalizedCountry,
        )
        val fyydLanguage = when {
            normalizedPreferred.size == 1 -> normalizedPreferred.first()
            normalizedPreferred.isEmpty() -> normalizedLanguage
            else -> null
        }
        val langKey = languageCacheKey(normalizedPreferred)

        val cacheKey = "browse:${normalizedTag ?: "top"}:$effectivePodcastCountry:${normalizedLanguage.orEmpty()}:$langKey"
        podcastCache.get(cacheKey)?.let { return@supervisorScope filterOutEmptyPodcasts(it) }

        val hasFilter = normalizedPreferred.isNotEmpty() || normalizedTag != null
        val fetchLimit = if (hasFilter) 40 else 30
        val gpodderLimit = if (hasFilter) 35 else 25

        val candidates = when (normalizedTag) {
            null -> {
                val appleTask = async { fetchAppleTopPodcasts(effectivePodcastCountry, limit = fetchLimit) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = fetchLimit, language = fyydLanguage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getTopPodcasts(limit = gpodderLimit)
                            .mapNotNull(::mapGpodderDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(appleTask.await())
                    addPodcastCandidates(fyydTask.await())
                    addPodcastCandidates(gpodderTask.await())
                }
            }

            "local" -> {
                val localLimit = if (normalizedPreferred.isNotEmpty()) 40 else 30
                val appleTask = async { fetchAppleTopPodcasts(effectivePodcastCountry, limit = localLimit) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = localLimit, language = fyydLanguage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(appleTask.await())
                    addPodcastCandidates(fyydTask.await())
                }
            }

            else -> {
                val spec = PODCAST_CATEGORIES[normalizedTag] ?: PodcastCategorySpec(
                    itunesGenreId = null,
                    queryTerm = normalizedTag,
                    gpodderTag = normalizedTag,
                )
                val itunesTask = async {
                    callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                        itunesApi.searchPodcasts(
                            query = spec.queryTerm,
                            country = effectivePodcastCountry,
                            genreId = spec.itunesGenreId,
                            limit = fetchLimit,
                        ).results.mapNotNull(::mapItunesDto)
                    }.orEmpty()
                }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.searchPodcasts(query = spec.queryTerm, limit = fetchLimit)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getByTag(tag = spec.gpodderTag, limit = gpodderLimit)
                            .mapNotNull(::mapGpodderDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(itunesTask.await())
                    addPodcastCandidates(fyydTask.await())
                    addPodcastCandidates(gpodderTask.await())
                }
            }
        }

        val ranked = filterOutEmptyPodcasts(
            DirectoryRanker.mergeAndRankPodcasts(
                candidates = candidates,
                limit = 50,
                preferredLanguages = normalizedPreferred,
            ),
        )
        if (ranked.isNotEmpty()) {
            podcastCache.put(cacheKey, ranked)
        }
        ranked
    }

    suspend fun searchRadioStations(
        query: String,
        deviceCountryCode: String = Locale.getDefault().country,
        preferredLanguages: Set<String> = emptySet(),
    ): List<RadioStationResult> = supervisorScope {
        val trimmed = query.trim()
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        if (trimmed.isEmpty()) {
            return@supervisorScope browseRadioStations(preferredLanguages = normalizedPreferred)
        }

        val normalizedDeviceCountry = normalizeCountryCode(deviceCountryCode)
        val langKey = languageCacheKey(normalizedPreferred)
        val cacheKey = "radio_search:${trimmed.lowercase(Locale.ROOT)}:$normalizedDeviceCountry:$langKey"
        radioCache.get(cacheKey)?.let { return@supervisorScope it }

        val isSpokenRadio = ContentLanguageFilter.isSpokenRadioContext(query = trimmed)
        val rbLanguage = if (isSpokenRadio) {
            ContentLanguageFilter.primaryRadioBrowserLanguage(normalizedPreferred)
        } else {
            null
        }
        val shouldQuerySoma = !isSpokenRadio || ContentLanguageFilter.shouldQuerySomaFm(
            allowedCodes = normalizedPreferred,
            isMusicContext = false,
        )

        val rbLimit = if (normalizedPreferred.isNotEmpty() || isSpokenRadio) 45 else 35

        val radioBrowserTask = async {
            fetchRadioBrowserWithFailover {
                it.searchStations(query = trimmed, language = rbLanguage, limit = rbLimit)
            }
        }
        val somaFmTask = async {
            if (!shouldQuerySoma) return@async emptyList()
            getSomaFmStations().filter { matchesStationQuery(it, trimmed) }
        }
        val radioGardenTask = async {
            searchRadioGarden(trimmed)
        }

        val candidates = buildList {
            addRadioCandidates(radioBrowserTask.await())
            addRadioCandidates(somaFmTask.await())
            addRadioCandidates(radioGardenTask.await())
        }

        val ranked = DirectoryRanker.mergeAndRankRadios(
            candidates = candidates,
            query = trimmed,
            deviceCountryCode = normalizedDeviceCountry,
            limit = 50,
            preferredLanguages = normalizedPreferred,
            strictLanguageFilter = isSpokenRadio,
        )
        if (ranked.isNotEmpty()) {
            radioCache.put(cacheKey, ranked)
        }
        ranked
    }

    /**
     * Browses live radio stations filtered by optional ISO [countryCode] and/or genre [tag],
     * aggregating Radio-Browser (4-mirror failover), SomaFM, and Radio Garden.
     */
    suspend fun browseRadioStations(
        countryCode: String? = null,
        tag: String? = null,
        preferredLanguages: Set<String> = emptySet(),
    ): List<RadioStationResult> = supervisorScope {
        val normalizedCountry = countryCode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        val deviceCountry = normalizedCountry ?: normalizeCountryCode(Locale.getDefault().country)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val langKey = languageCacheKey(normalizedPreferred)

        val isSpokenContext = ContentLanguageFilter.isSpokenRadioContext(tag = normalizedTag)
        val rbLanguage = if (isSpokenContext) {
            ContentLanguageFilter.primaryRadioBrowserLanguage(normalizedPreferred)
        } else {
            null
        }
        val shouldQuerySoma = !isSpokenContext || ContentLanguageFilter.shouldQuerySomaFm(
            allowedCodes = normalizedPreferred,
            isMusicContext = false,
        )

        val cacheKey = "radio_browse:${normalizedCountry.orEmpty()}:${normalizedTag.orEmpty()}:$deviceCountry:$langKey"
        radioCache.get(cacheKey)?.let { return@supervisorScope it }

        val hasFilter = normalizedPreferred.isNotEmpty() || normalizedCountry != null || normalizedTag != null
        val rbLimit = if (hasFilter) 45 else 35

        val radioBrowserTask = async {
            fetchRadioBrowserWithFailover { api ->
                if (normalizedCountry == null && normalizedTag == null && rbLanguage == null) {
                    api.getTopStations(limit = rbLimit)
                } else {
                    api.browseStations(
                        countryCode = normalizedCountry,
                        tag = normalizedTag,
                        language = rbLanguage,
                        limit = rbLimit,
                    )
                }
            }
        }
        val somaFmTask = async {
            val countryMatches = normalizedCountry == null || normalizedCountry == "US"
            if (!countryMatches || !shouldQuerySoma) return@async emptyList()
            val stations = getSomaFmStations()
            if (normalizedTag != null) {
                stations.filter { matchesStationQuery(it, normalizedTag) }
            } else {
                stations
            }
        }
        val radioGardenTask = async {
            val gardenQuery = normalizedTag ?: normalizedCountry ?: return@async emptyList()
            val results = searchRadioGarden(gardenQuery)
            if (normalizedCountry != null) {
                results.filter {
                    it.countryCode.isBlank() || it.countryCode.equals(normalizedCountry, ignoreCase = true)
                }
            } else {
                results
            }
        }

        val candidates = buildList {
            addRadioCandidates(radioBrowserTask.await())
            addRadioCandidates(somaFmTask.await())
            addRadioCandidates(radioGardenTask.await())
        }

        val ranked = DirectoryRanker.mergeAndRankRadios(
            candidates = candidates,
            query = normalizedTag.orEmpty(),
            deviceCountryCode = deviceCountry,
            limit = 50,
            preferredLanguages = normalizedPreferred,
            strictLanguageFilter = isSpokenContext,
        )
        if (ranked.isNotEmpty()) {
            radioCache.put(cacheKey, ranked)
        }
        ranked
    }

    /**
     * Fetches the next page of podcasts for pull-up pagination, querying deeper provider pages
     * / expanded limits and excluding any feed URLs already shown or marked empty.
     */
    suspend fun loadMorePodcasts(
        query: String,
        categoryTag: String?,
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
        page: Int,
        existingFeedUrls: Set<String>,
    ): List<PodcastSearchResult> = supervisorScope {
        val safePage = page.coerceAtLeast(1)
        val trimmed = query.trim()
        val normalizedTag = categoryTag?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val normalizedCountry = normalizeCountryCode(countryCode)
        val normalizedLanguage = languageCode.trim().lowercase(Locale.ROOT).takeIf { it.length == 2 }
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val effectivePodcastCountry = ContentLanguageFilter.primaryStoreCountry(
            allowedCodes = normalizedPreferred,
            deviceCountry = normalizedCountry,
        )
        val fyydLanguage = when {
            normalizedPreferred.size == 1 -> normalizedPreferred.first()
            normalizedPreferred.isEmpty() -> normalizedLanguage
            else -> null
        }
        val existingKeys = canonicalUrlKeySet(existingFeedUrls)

        val itunesLimit = (40 * (safePage + 1)).coerceAtMost(160)
        val gpodderLimit = (35 * (safePage + 1)).coerceAtMost(100)
        val appleLimit = (40 * (safePage + 1)).coerceAtMost(100)

        val candidates = when {
            trimmed.isNotEmpty() -> {
                val itunesTask = async {
                    callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                        itunesApi.searchPodcasts(
                            query = trimmed,
                            country = effectivePodcastCountry,
                            limit = itunesLimit,
                        ).results.mapNotNull(::mapItunesDto)
                    }.orEmpty()
                }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.searchPodcasts(query = trimmed, limit = 40, page = safePage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    if (safePage > 1) return@async emptyList()
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.searchPodcasts(query = trimmed)
                            .mapNotNull(::mapGpodderDto)
                    }.orEmpty()
                }
                val podcastIndexTask = async {
                    searchPodcastIndexIfConfigured(
                        query = trimmed,
                        max = (30 * (safePage + 1)).coerceAtMost(100),
                    )
                }

                buildList {
                    addPodcastCandidates(podcastIndexTask.await())
                    addPodcastCandidates(itunesTask.await())
                    addPodcastCandidates(fyydTask.await())
                    addPodcastCandidates(gpodderTask.await())
                }
            }

            normalizedTag == null -> {
                val appleTask = async { fetchAppleTopPodcasts(effectivePodcastCountry, limit = appleLimit) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = 40, language = fyydLanguage, page = safePage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getTopPodcasts(limit = gpodderLimit)
                            .mapNotNull(::mapGpodderDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(appleTask.await())
                    addPodcastCandidates(fyydTask.await())
                    addPodcastCandidates(gpodderTask.await())
                }
            }

            normalizedTag == "local" -> {
                val appleTask = async { fetchAppleTopPodcasts(effectivePodcastCountry, limit = appleLimit) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = 40, language = fyydLanguage, page = safePage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(appleTask.await())
                    addPodcastCandidates(fyydTask.await())
                }
            }

            else -> {
                val spec = PODCAST_CATEGORIES[normalizedTag] ?: PodcastCategorySpec(
                    itunesGenreId = null,
                    queryTerm = normalizedTag,
                    gpodderTag = normalizedTag,
                )
                val itunesTask = async {
                    callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                        itunesApi.searchPodcasts(
                            query = spec.queryTerm,
                            country = effectivePodcastCountry,
                            genreId = spec.itunesGenreId,
                            limit = itunesLimit,
                        ).results.mapNotNull(::mapItunesDto)
                    }.orEmpty()
                }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.searchPodcasts(query = spec.queryTerm, limit = 40, page = safePage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getByTag(tag = spec.gpodderTag, limit = gpodderLimit)
                            .mapNotNull(::mapGpodderDto)
                    }.orEmpty()
                }

                buildList {
                    addPodcastCandidates(itunesTask.await())
                    addPodcastCandidates(fyydTask.await())
                    addPodcastCandidates(gpodderTask.await())
                }
            }
        }

        val ranked = DirectoryRanker.mergeAndRankPodcasts(
            candidates = candidates,
            query = trimmed,
            limit = candidates.size.coerceAtLeast(160),
            preferredLanguages = normalizedPreferred,
        )
        filterOutEmptyPodcasts(ranked)
            .filter { DirectoryRanker.canonicalUrlKey(it.feedUrl) !in existingKeys }
            .take(40)
    }

    /**
     * Fetches the next page of live radio stations from Radio-Browser using offset pagination and
     * perceptual-safe `bitrateMin` hints so high-efficiency low-bitrate codecs (Opus/AAC+ 64k)
     * are preserved.
     */
    suspend fun loadMoreRadioStations(
        query: String,
        countryCode: String? = null,
        tag: String? = null,
        preferredLanguages: Set<String> = emptySet(),
        qualityFilter: RadioQualityFilter = RadioQualityFilter.ALL,
        page: Int,
        existingStreamUrls: Set<String>,
    ): List<RadioStationResult> = supervisorScope {
        val safePage = page.coerceAtLeast(1)
        val offset = safePage * 40
        val trimmed = query.trim()
        val normalizedCountry = countryCode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        val deviceCountry = normalizedCountry ?: normalizeCountryCode(Locale.getDefault().country)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val isSpokenContext = ContentLanguageFilter.isSpokenRadioContext(
            query = trimmed,
            tag = normalizedTag,
        )
        val rbLanguage = if (isSpokenContext) {
            ContentLanguageFilter.primaryRadioBrowserLanguage(normalizedPreferred)
        } else {
            null
        }
        val bitrateMin = radioBitrateMinFor(qualityFilter)
        val existingKeys = canonicalUrlKeySet(existingStreamUrls)

        val stations = fetchRadioBrowserWithFailover { api ->
            when {
                trimmed.isNotEmpty() -> api.searchStations(
                    query = trimmed,
                    language = rbLanguage,
                    limit = 40,
                    offset = offset,
                    bitrateMin = bitrateMin,
                )

                normalizedCountry == null && normalizedTag == null && rbLanguage == null && bitrateMin == null ->
                    api.getTopStations(
                        limit = 40,
                        offset = offset,
                        bitrateMin = null,
                    )

                else -> api.browseStations(
                    countryCode = normalizedCountry,
                    tag = normalizedTag,
                    language = rbLanguage,
                    limit = 40,
                    offset = offset,
                    bitrateMin = bitrateMin,
                )
            }
        }

        val candidates = ArrayList<RankedRadioCandidate>(stations.size).apply {
            addRadioCandidates(stations)
        }

        DirectoryRanker.mergeAndRankRadios(
            candidates = candidates,
            query = trimmed.ifEmpty { normalizedTag.orEmpty() },
            deviceCountryCode = deviceCountry,
            limit = 80,
            preferredLanguages = normalizedPreferred,
            strictLanguageFilter = isSpokenContext,
        )
            .filter { station ->
                station.matchesQuality(qualityFilter) &&
                    DirectoryRanker.canonicalUrlKey(station.streamUrl) !in existingKeys
            }
            .take(40)
    }

    /**
     * Fetches the next page of public-domain audiobooks from LibriVox (offset pagination) and
     * Internet Archive (1-based page pagination), excluding already displayed feed URLs.
     */
    suspend fun loadMoreAudiobooks(
        query: String,
        languageCode: String = Locale.getDefault().language,
        preferredLanguages: Set<String> = emptySet(),
        page: Int,
        existingFeedUrls: Set<String>,
    ): List<AudiobookSearchResult> = supervisorScope {
        val safePage = page.coerceAtLeast(1)
        val trimmed = query.trim()
        val normalizedLanguage = normalizeLanguageCode(languageCode)
        val normalizedPreferred = normalizePreferredLanguages(preferredLanguages)
        val existingKeys = canonicalUrlKeySet(existingFeedUrls)

        val libriVoxTask = async {
            searchLibriVox(
                query = trimmed,
                limit = 25,
                offset = safePage * 25,
            )
        }
        val archiveTask = async {
            searchArchiveAudiobooks(
                query = trimmed,
                limit = 25,
                page = safePage + 1,
                preferredLanguages = normalizedPreferred,
            )
        }

        val candidates = buildList {
            addAudiobookCandidates(libriVoxTask.await())
            addAudiobookCandidates(archiveTask.await())
        }

        DirectoryRanker.mergeAndRankAudiobooks(
            candidates = candidates,
            query = trimmed,
            deviceLanguage = normalizedLanguage,
            limit = 80,
            preferredLanguages = normalizedPreferred,
        )
            .filter { DirectoryRanker.canonicalUrlKey(it.feedUrl) !in existingKeys }
            .take(40)
    }

    /**
     * Fetches chapters for an audiobook preview, supporting both LibriVox HTTP RSS feeds
     * and Internet Archive `archive://identifier` virtual feeds.
     */
    suspend fun fetchAudiobookPreview(book: AudiobookSearchResult): Result<ParsedFeed> {
        val cleanFeed = book.feedUrl.trim()
        val fallbackId = book.archiveIdentifier?.trim()?.takeIf { it.isNotEmpty() }

        if (cleanFeed.startsWith("archive://", ignoreCase = true) ||
            (!cleanFeed.startsWith("http://", ignoreCase = true) &&
                !cleanFeed.startsWith("https://", ignoreCase = true) &&
                fallbackId != null)
        ) {
            val identifier = cleanFeed
                .removePrefix("archive://")
                .trim()
                .ifBlank { fallbackId.orEmpty() }
            return fetchArchiveAudiobookPreview(identifier, book)
        }

        val rssResult = fetchRssAudiobookPreview(cleanFeed)
        if (rssResult.isSuccess) {
            return rssResult
        }
        if (fallbackId != null) {
            return fetchArchiveAudiobookPreview(fallbackId, book)
        }
        return rssResult
    }

    private suspend fun fetchArchiveAudiobookPreview(
        identifier: String,
        book: AudiobookSearchResult,
    ): Result<ParsedFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanId = identifier.trim()
            require(cleanId.isNotBlank()) { "Missing Internet Archive identifier" }
            val request = Request.Builder()
                .url("https://archive.org/metadata/$cleanId")
                .build()
            val metadata = sharedClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} al leer metadatos de Archive")
                }
                val bodyStream = response.body?.byteStream() ?: error("Metadatos vacíos de Archive")
                bodyStream.use { ArchiveMetadataStreamParser.parseMetadataStream(it) }
            }
            val parsed = DirectoryRanker.buildArchiveAudiobookChapters(cleanId, metadata)
            if (parsed.episodes.isEmpty()) {
                throw EmptyFeedException()
            }
            parsed.copy(
                title = parsed.title.ifBlank { book.title },
                author = parsed.author.ifBlank { book.subtitle },
                artworkUrl = parsed.artworkUrl ?: book.artworkUrl,
            )
        }.onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun fetchRssAudiobookPreview(feedUrl: String): Result<ParsedFeed> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = buildValidatedHttpRequest(feedUrl)
                sharedClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code} al leer el feed")
                    }
                    val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
                    val parsed = bodyStream.use { stream ->
                        RssFeedParser.parse(
                            inputStream = stream,
                            options = RssParseOptions(
                                maxEpisodes = Int.MAX_VALUE,
                                batchSize = 64,
                                maxDescriptionChars = 30_720,
                                preserveAscendingOrder = true,
                            ),
                        )
                    }
                    if (parsed.episodes.isEmpty()) {
                        throw EmptyFeedException()
                    }
                    parsed
                }
            }.onFailure { if (it is CancellationException) throw it }
        }

    /**
     * Fetches and parses a podcast RSS feed for preview via [sharedClient] (populating OkHttp's
     * disk cache for instant subsequent subscriptions), capping returned episodes to
     * [maxEpisodes] (default [PREVIEW_EPISODE_LIMIT]) and cancelling the socket early when truncated.
     */
    suspend fun fetchPodcastPreview(
        feedUrl: String,
        maxEpisodes: Int = PREVIEW_EPISODE_LIMIT,
    ): Result<ParsedFeed> = withContext(Dispatchers.IO) {
        val effectiveLimit = maxEpisodes.coerceAtLeast(1)
        runCatching {
            val cleanUrl = feedUrl.trim()
            val request = buildValidatedHttpRequest(cleanUrl)
            val call = sharedClient.newCall(request)
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} al leer el feed")
                }
                val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
                var header: ParsedChannelHeader? = null
                val episodes = ArrayList<ParsedEpisode>(effectiveLimit)
                val summary = bodyStream.use { stream ->
                    RssFeedParser.parseStreaming(
                        inputStream = stream,
                        options = RssParseOptions(
                            maxEpisodes = effectiveLimit,
                            batchSize = effectiveLimit,
                            maxDescriptionChars = 30_720,
                        ),
                        onHeader = { header = it },
                        onEpisodeBatch = { episodes.addAll(it) },
                    ).also { streamSummary ->
                        if (streamSummary.stoppedEarly) {
                            runCatching { call.cancel() }
                        }
                    }
                }
                if (episodes.isEmpty()) {
                    markFeedEmpty(cleanUrl)
                    throw EmptyFeedException()
                }
                val resolvedHeader = header ?: summary.header
                ParsedFeed(
                    title = resolvedHeader.title,
                    author = resolvedHeader.author,
                    description = resolvedHeader.description,
                    websiteUrl = resolvedHeader.websiteUrl,
                    artworkUrl = resolvedHeader.artworkUrl,
                    episodes = if (episodes.size > effectiveLimit) {
                        episodes.take(effectiveLimit)
                    } else {
                        episodes
                    },
                )
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    private fun buildValidatedHttpRequest(rawUrl: String): Request {
        val cleanUrl = rawUrl.trim()
        require(
            cleanUrl.startsWith("http://", ignoreCase = true) ||
                cleanUrl.startsWith("https://", ignoreCase = true),
        ) {
            "Invalid RSS feed URL"
        }
        return Request.Builder().url(cleanUrl).build()
    }

    private suspend fun searchPodcastIndexIfConfigured(
        query: String,
        max: Int = 20,
    ): List<PodcastSearchResult> {
        val creds = podcastIndexCredentials ?: return emptyList()
        return callProvider(PROVIDER_PODCAST_INDEX, TIER1_TIMEOUT_MS) {
            val epochSec = (System.currentTimeMillis() / 1_000L).toString()
            val authHash = CryptoHash.podcastIndexLegacyApiV1AuthSha1(
                "${creds.apiKey}${creds.apiSecret}$epochSec",
            )
            podcastIndexApi.searchPodcasts(
                query = query,
                max = max,
                authKey = creds.apiKey,
                authDate = epochSec,
                authorization = authHash,
            ).feeds.mapNotNull(::mapPodcastIndexDto)
        }.orEmpty()
    }

    private suspend fun fetchAppleTopPodcasts(
        countryCode: String,
        limit: Int = 20,
        timeoutMs: Long = TIER1_TIMEOUT_MS,
    ): List<PodcastSearchResult> {
        val country = normalizeCountryCode(countryCode).lowercase(Locale.ROOT)
        val entries = callProvider(PROVIDER_APPLE_CHARTS, timeoutMs) {
            appleChartsApi.getTopPodcasts(country = country, limit = limit).feed.results
        }.orEmpty()
        if (entries.isEmpty()) return emptyList()

        val ids = entries.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }
        if (ids.isEmpty()) return emptyList()

        val lookupResults = callProvider(PROVIDER_ITUNES, timeoutMs) {
            itunesApi.lookupPodcasts(ids = ids.joinToString(",")).results
        }.orEmpty()
        if (lookupResults.isEmpty()) return emptyList()

        val byId = lookupResults.associateBy { it.collectionId.toString() }
        val mapped = ArrayList<PodcastSearchResult>(entries.size)
        for (entry in entries) {
            val dto = byId[entry.id.trim()] ?: continue
            if (dto.trackCount != null && dto.trackCount <= 0) continue
            val feed = dto.feedUrl?.trim()?.takeIf { it.isNotBlank() } ?: continue
            mapped.add(
                PodcastSearchResult(
                    provider = DirectoryProvider.APPLE_CHARTS,
                    title = dto.collectionName.ifBlank { entry.name }.trim(),
                    subtitle = dto.artistName.ifBlank { entry.artistName }.trim(),
                    artworkUrl = dto.artworkUrl600?.ifBlank { null }
                        ?: dto.artworkUrl100?.ifBlank { null }
                        ?: entry.artworkUrl100?.ifBlank { null },
                    feedUrl = feed,
                ),
            )
        }
        if (mapped.isNotEmpty()) return mapped

        return lookupResults.mapNotNull { dto ->
            if (dto.trackCount != null && dto.trackCount <= 0) return@mapNotNull null
            val feed = dto.feedUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            PodcastSearchResult(
                provider = DirectoryProvider.APPLE_CHARTS,
                title = dto.collectionName.trim(),
                subtitle = dto.artistName.trim(),
                artworkUrl = dto.artworkUrl600?.ifBlank { null } ?: dto.artworkUrl100?.ifBlank { null },
                feedUrl = feed,
            )
        }
    }

    private suspend fun fetchRadioBrowserWithFailover(
        block: suspend (RadioBrowserApiService) -> List<RadioBrowserStationDto>,
    ): List<RadioStationResult> {
        radioBrowserApis.forEachIndexed { index, api ->
            val stations = callProvider("radio_browser:$index", TIER1_TIMEOUT_MS) {
                block(api).mapNotNull(::mapRadioDto)
            }
            if (stations != null) {
                return stations
            }
        }
        return emptyList()
    }

    private suspend fun fetchRadioBrowserFastFirstMirror(
        timeoutMs: Long = FAST_TIER_TIMEOUT_MS,
        block: suspend (RadioBrowserApiService) -> List<RadioBrowserStationDto>,
    ): List<RadioStationResult> {
        val totalMirrors = radioBrowserApis.size
        if (totalMirrors == 0) return emptyList()

        val startIndex = preferredMirrorIndex.coerceIn(0, totalMirrors - 1)
        val healthyMirrors = (0 until totalMirrors)
            .map { offset -> (startIndex + offset) % totalMirrors }
            .filter { index -> circuitBreaker.isAvailable("radio_browser:$index") }
        if (healthyMirrors.isEmpty()) return emptyList()

        val firstIndex = healthyMirrors.first()
        val firstTimeout = minOf(FAST_MIRROR_TIMEOUT_MS, timeoutMs)
        val firstResult = callProvider("radio_browser:$firstIndex", firstTimeout) {
            block(radioBrowserApis[firstIndex]).mapNotNull(::mapRadioDto)
        }
        if (firstResult != null) {
            preferredMirrorIndex = firstIndex
            return firstResult
        }

        val fallbackIndex = healthyMirrors.getOrNull(1) ?: return emptyList()
        val fallbackResult = callProvider("radio_browser:$fallbackIndex", timeoutMs) {
            block(radioBrowserApis[fallbackIndex]).mapNotNull(::mapRadioDto)
        }
        if (fallbackResult != null) {
            preferredMirrorIndex = fallbackIndex
            return fallbackResult
        }
        return emptyList()
    }

    private suspend fun searchLibriVox(
        query: String,
        limit: Int = 25,
        offset: Int = 0,
        timeoutMs: Long = TIER1_TIMEOUT_MS,
    ): List<AudiobookSearchResult> {
        val titleQuery = query.trim().takeIf { it.isNotEmpty() }?.let { "^$it" }
        return callProvider(PROVIDER_LIBRIVOX, timeoutMs) {
            libriVoxApi.getAudiobooks(
                title = titleQuery,
                limit = limit,
                offset = offset,
            ).books.mapNotNull(::mapLibriVoxDto)
        }.orEmpty()
    }

    private suspend fun searchArchiveAudiobooks(
        query: String,
        limit: Int = 20,
        page: Int = 1,
        timeoutMs: Long = TIER1_TIMEOUT_MS,
        preferredLanguages: Set<String> = emptySet(),
    ): List<AudiobookSearchResult> {
        val trimmed = query.trim()
        val baseQuery = if (trimmed.isEmpty()) {
            "mediatype:(audio) AND collection:(librivoxaudio)"
        } else {
            val sanitized = trimmed.replace("\"", "").trim()
            "mediatype:(audio) AND (collection:(librivoxaudio) OR subject:(audiobook OR audiobooks)) AND (title:($sanitized) OR creator:($sanitized))"
        }
        val languageClause = ContentLanguageFilter.buildArchiveLanguageClause(preferredLanguages)
        val luceneQuery = if (languageClause != null) {
            "$baseQuery AND $languageClause"
        } else {
            baseQuery
        }
        return callProvider(PROVIDER_INTERNET_ARCHIVE, timeoutMs) {
            archiveApi.searchAudiobooks(
                query = luceneQuery,
                rows = limit,
                page = page,
            ).response.docs.mapNotNull(::mapArchiveDocDto)
        }.orEmpty()
    }

    private fun canonicalUrlKeySet(urls: Set<String>): Set<String> {
        if (urls.isEmpty()) return emptySet()
        return urls.mapNotNullTo(HashSet(urls.size)) { raw ->
            DirectoryRanker.canonicalUrlKey(raw).takeIf { it.isNotEmpty() }
        }
    }

    private fun radioBitrateMinFor(qualityFilter: RadioQualityFilter): Int? = when (qualityFilter) {
        RadioQualityFilter.HQ_128 -> 64
        RadioQualityFilter.HIFI_192 -> 96
        RadioQualityFilter.ALL, RadioQualityFilter.MODERN_CODEC -> null
    }

    private suspend fun getSomaFmStations(): List<RadioStationResult> {
        val now = System.currentTimeMillis()
        cachedSomaFm?.takeIf { now - it.storedAtMs < CACHE_TTL_MS }?.let { return it.value }

        val stations = callProvider(PROVIDER_SOMAFM, TIER1_TIMEOUT_MS) {
            somaFmApi.getChannels().channels.mapNotNull(::mapSomaFmDto)
        }.orEmpty()
        if (stations.isNotEmpty()) {
            cachedSomaFm = TimedValue(stations, now)
        }
        return stations
    }

    private suspend fun searchRadioGarden(query: String): List<RadioStationResult> {
        return callProvider(PROVIDER_RADIO_GARDEN, TIER2_TIMEOUT_MS) {
            radioGardenApi.search(query = query)
                .hits
                .hits
                .mapNotNull(::mapRadioGardenHit)
        }.orEmpty()
    }

    private suspend fun <T> callProvider(
        providerKey: String,
        timeoutMs: Long,
        block: suspend () -> T,
    ): T? {
        if (!circuitBreaker.isAvailable(providerKey)) return null
        var succeeded = false
        val result = withTimeoutOrNull(timeoutMs) {
            try {
                block().also { succeeded = true }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
        if (succeeded && result != null) {
            circuitBreaker.recordSuccess(providerKey)
        } else {
            circuitBreaker.recordFailure(providerKey)
        }
        return result
    }

    private fun MutableList<RankedPodcastCandidate>.addPodcastCandidates(items: List<PodcastSearchResult>) {
        items.forEachIndexed { index, item ->
            add(RankedPodcastCandidate(item = item, providerRank = index))
        }
    }

    private fun MutableList<RankedRadioCandidate>.addRadioCandidates(items: List<RadioStationResult>) {
        items.forEachIndexed { index, item ->
            add(RankedRadioCandidate(item = item, providerRank = index))
        }
    }

    private fun MutableList<RankedAudiobookCandidate>.addAudiobookCandidates(items: List<AudiobookSearchResult>) {
        items.forEachIndexed { index, item ->
            add(RankedAudiobookCandidate(item = item, providerRank = index))
        }
    }

    private fun matchesStationQuery(station: RadioStationResult, query: String): Boolean {
        return station.title.contains(query, ignoreCase = true) ||
            station.subtitle.contains(query, ignoreCase = true)
    }

    private fun normalizeCountryCode(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return if (trimmed.length == 2 && trimmed.all { it.isLetter() }) {
            trimmed.uppercase(Locale.ROOT)
        } else {
            "US"
        }
    }

    private fun normalizeLanguageCode(raw: String?): String {
        val trimmed = (raw ?: Locale.getDefault().language).trim().lowercase(Locale.ROOT)
        return if (trimmed.length == 2 && trimmed.all { it.isLetter() }) {
            trimmed
        } else {
            "en"
        }
    }

    private fun normalizePreferredLanguages(raw: Set<String>): Set<String> {
        if (raw.isEmpty()) return emptySet()
        return raw.mapNotNullTo(LinkedHashSet()) { ContentLanguageFilter.normalizeLanguageCode(it) }
    }

    private fun languageCacheKey(preferredLanguages: Set<String>): String {
        return if (preferredLanguages.isEmpty()) "" else preferredLanguages.sorted().joinToString(",")
    }

    private fun mapItunesDto(dto: ItunesPodcastDto): PodcastSearchResult? {
        if (dto.trackCount != null && dto.trackCount <= 0) return null
        val feed = dto.feedUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val title = dto.collectionName.trim().takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.ITUNES,
            title = title,
            subtitle = dto.artistName.trim(),
            artworkUrl = dto.artworkUrl600?.ifBlank { null } ?: dto.artworkUrl100?.ifBlank { null },
            feedUrl = feed,
        )
    }

    private fun mapFyydDto(dto: FyydPodcastDto): PodcastSearchResult? {
        if ((dto.ecount != null && dto.ecount <= 0) || (dto.status != null && dto.status != 0)) return null
        val feed = dto.xmlURL?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val title = dto.title.trim().takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.FYYD,
            title = title,
            subtitle = dto.author?.trim().orEmpty(),
            artworkUrl = dto.imgURL?.ifBlank { null } ?: dto.thumbImageURL?.ifBlank { null },
            feedUrl = feed,
            language = dto.language?.trim().orEmpty(),
        )
    }

    private fun mapPodcastIndexDto(dto: PodcastIndexFeedDto): PodcastSearchResult? {
        if (dto.dead != 0 || (dto.episodeCount != null && dto.episodeCount <= 0)) return null
        val feed = dto.url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.PODCAST_INDEX,
            title = dto.title.trim(),
            subtitle = dto.author.trim(),
            artworkUrl = dto.artwork?.ifBlank { null } ?: dto.image?.ifBlank { null },
            feedUrl = feed,
        )
    }

    private fun mapGpodderDto(dto: GpodderPodcastDto): PodcastSearchResult? {
        val feed = dto.url.trim().takeIf { it.isNotBlank() } ?: return null
        val title = dto.title.trim().takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.GPODDER,
            title = title,
            subtitle = dto.author?.trim().orEmpty(),
            artworkUrl = dto.logoUrl?.trim()?.ifBlank { null }
                ?: dto.scaledLogoUrl?.trim()?.ifBlank { null },
            feedUrl = feed,
        )
    }

    private fun mapRadioDto(dto: RadioBrowserStationDto): RadioStationResult? {
        if (dto.lastcheckok != 1) return null
        val stream = dto.urlResolved.ifBlank { dto.url }.trim()
        if (stream.isEmpty()) return null
        val title = dto.name.trim().takeIf { it.isNotBlank() } ?: return null
        return RadioStationResult(
            provider = DirectoryProvider.RADIO_BROWSER,
            title = title,
            subtitle = listOfNotNull(
                dto.codec.takeIf { it.isNotBlank() },
                dto.bitrate.takeIf { it > 0 }?.let { "${it}kbps" },
                dto.countrycode.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            artworkUrl = dto.favicon.takeIf { it.isNotBlank() },
            streamUrl = stream,
            codec = dto.codec.trim(),
            bitrateKbps = dto.bitrate,
            isHls = dto.hls == 1,
            countryCode = dto.countrycode.trim().uppercase(Locale.ROOT),
            language = dto.language.trim(),
        )
    }

    private fun mapSomaFmDto(dto: SomaFmChannelDto): RadioStationResult? {
        if (dto.id.isBlank() || dto.title.isBlank()) return null
        return RadioStationResult(
            provider = DirectoryProvider.SOMAFM,
            title = "SomaFM: ${dto.title.trim()}",
            subtitle = "AAC · 128kbps · ${dto.genre.replace('|', ' ')}",
            artworkUrl = dto.xlimage?.ifBlank { null } ?: dto.image?.ifBlank { null },
            streamUrl = "https://ice2.somafm.com/${dto.id}-128-aac",
            codec = "AAC",
            bitrateKbps = 128,
            isHls = false,
            countryCode = "US",
        )
    }

    private fun mapRadioGardenHit(hit: RadioGardenHit): RadioStationResult? {
        val src = hit.source
        if (!src.type.equals("channel", ignoreCase = true)) return null
        val channelId = src.url.trimEnd('/').substringAfterLast('/').trim()
        val title = src.title.trim()
        if (channelId.isEmpty() || title.isEmpty()) return null
        return RadioStationResult(
            provider = DirectoryProvider.RADIO_GARDEN,
            title = title,
            subtitle = src.subtitle.trim(),
            artworkUrl = null,
            streamUrl = "https://radio.garden/api/ara/content/listen/$channelId/channel.mp3",
            codec = "MP3",
            bitrateKbps = 0,
            isHls = false,
            countryCode = src.code.trim().uppercase(Locale.ROOT),
        )
    }

    private fun mapLibriVoxDto(dto: LibriVoxBookDto): AudiobookSearchResult? {
        if (dto.numSections?.trim()?.toIntOrNull()?.let { it <= 0 } == true) return null
        val title = dto.title.trim().takeIf { it.isNotEmpty() } ?: return null
        val archiveId = extractArchiveIdentifier(dto.urlIarchive)
        val feedUrl = dto.urlRss?.trim()?.takeIf { it.isNotEmpty() }
            ?: archiveId?.let { "archive://$it" }
            ?: return null
        val author = dto.authors
            .mapNotNull { authorDto ->
                "${authorDto.firstName.trim()} ${authorDto.lastName.trim()}"
                    .trim()
                    .takeIf { it.isNotEmpty() }
            }
            .joinToString(", ")

        return AudiobookSearchResult(
            provider = DirectoryProvider.LIBRIVOX,
            title = title,
            subtitle = author,
            artworkUrl = archiveId?.let { "https://archive.org/services/img/$it" },
            feedUrl = feedUrl,
            archiveIdentifier = archiveId,
            language = dto.language.trim(),
            totalTime = dto.totaltime.trim(),
        )
    }

    private fun mapArchiveDocDto(dto: ArchiveSearchDocDto): AudiobookSearchResult? {
        val identifier = dto.identifier.trim().takeIf { it.isNotEmpty() } ?: return null
        val title = dto.title.firstArchiveString().takeIf { it.isNotEmpty() } ?: return null
        return AudiobookSearchResult(
            provider = DirectoryProvider.INTERNET_ARCHIVE,
            title = title,
            subtitle = dto.creator.firstArchiveString(),
            artworkUrl = "https://archive.org/services/img/$identifier",
            feedUrl = "archive://$identifier",
            archiveIdentifier = identifier,
            language = dto.language.firstArchiveString(),
            totalTime = "",
        )
    }

    private fun extractArchiveIdentifier(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val marker = "/details/"
        val idx = trimmed.indexOf(marker, ignoreCase = true)
        val candidate = if (idx >= 0) {
            trimmed.substring(idx + marker.length)
        } else {
            trimmed.substringAfterLast('/')
        }
        return candidate
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private suspend fun readDiskCache(
        countryCode: String,
        languageCode: String,
        langKey: String,
    ): DiskCacheReadResult? = withContext(Dispatchers.IO) {
        runCatching {
            val file = diskCacheFileFor(langKey)
            if (!file.exists() || !file.isFile) return@runCatching null
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return@runCatching null
            val dto = OkHttpFactory.json.decodeFromString(ExploreCatalogCacheDto.serializer(), raw)
            if (!dto.countryCode.equals(countryCode, ignoreCase = true) ||
                !dto.languageCode.equals(languageCode, ignoreCase = true) ||
                dto.langKey != langKey
            ) {
                return@runCatching null
            }

            val ageMs = System.currentTimeMillis() - dto.storedAtMs
            if (ageMs < 0L || ageMs >= STALE_DISK_CACHE_MAX_MS) {
                return@runCatching null
            }

            val result = dto.toDomain()
            if (result.podcasts.isEmpty() && result.stations.isEmpty() && result.audiobooks.isEmpty()) {
                return@runCatching null
            }
            DiskCacheReadResult(
                result = result,
                isFresh = ageMs < FRESH_DISK_CACHE_MS,
            )
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
    }

    private suspend fun writeDiskCache(
        countryCode: String,
        languageCode: String,
        langKey: String,
        result: UnifiedSearchResult,
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val dto = ExploreCatalogCacheDto.fromDomain(
                countryCode = countryCode,
                languageCode = languageCode,
                langKey = langKey,
                storedAtMs = System.currentTimeMillis(),
                result = result,
            )
            val encoded = OkHttpFactory.json.encodeToString(ExploreCatalogCacheDto.serializer(), dto)
            val cacheFile = diskCacheFileFor(langKey)
            val parent = cacheFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tempFile = File(parent, "${cacheFile.name}.tmp")
            tempFile.writeText(encoded, Charsets.UTF_8)
            if (!tempFile.renameTo(cacheFile)) {
                cacheFile.writeText(encoded, Charsets.UTF_8)
                tempFile.delete()
            }
            pruneDiskCacheFiles(parent ?: appContext.cacheDir, keepFile = cacheFile)
        }.onFailure { if (it is CancellationException) throw it }
    }

    private fun pruneDiskCacheFiles(cacheDir: File, keepFile: File) {
        val files = cacheDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(DISK_CACHE_FILE_PREFIX) &&
                file.name.endsWith(DISK_CACHE_FILE_SUFFIX)
        } ?: return

        val now = System.currentTimeMillis()
        val retained = ArrayList<File>(files.size)
        for (file in files) {
            val ageMs = now - file.lastModified()
            if (file.absolutePath != keepFile.absolutePath && ageMs > STALE_DISK_CACHE_MAX_MS) {
                file.delete()
            } else {
                retained.add(file)
            }
        }

        if (retained.size > MAX_DISK_CACHE_FILES) {
            retained
                .sortedWith(
                    compareByDescending<File> { it.absolutePath == keepFile.absolutePath }
                        .thenByDescending { it.lastModified() },
                )
                .drop(MAX_DISK_CACHE_FILES)
                .forEach { it.delete() }
        }
    }

    private fun <T> createService(baseUrl: String, serviceClass: Class<T>): T {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(sharedClient)
            .addConverterFactory(converterFactory)
            .build()
            .create(serviceClass)
    }

    private data class DiskCacheReadResult(
        val result: UnifiedSearchResult,
        val isFresh: Boolean,
    )

    @Serializable
    private data class ExploreCatalogCacheDto(
        val countryCode: String = "",
        val languageCode: String = "",
        val langKey: String = "",
        val storedAtMs: Long = 0L,
        val podcasts: List<CachedPodcastDto> = emptyList(),
        val stations: List<CachedRadioDto> = emptyList(),
        val audiobooks: List<CachedAudiobookDto> = emptyList(),
    ) {
        fun toDomain(): UnifiedSearchResult = UnifiedSearchResult(
            podcasts = podcasts.map {
                PodcastSearchResult(
                    provider = parseProvider(it.provider, DirectoryProvider.APPLE_CHARTS),
                    title = it.title,
                    subtitle = it.subtitle,
                    artworkUrl = it.artworkUrl,
                    feedUrl = it.feedUrl,
                    language = it.language,
                )
            },
            stations = stations.map {
                RadioStationResult(
                    provider = parseProvider(it.provider, DirectoryProvider.RADIO_BROWSER),
                    title = it.title,
                    subtitle = it.subtitle,
                    artworkUrl = it.artworkUrl,
                    streamUrl = it.streamUrl,
                    codec = it.codec,
                    bitrateKbps = it.bitrateKbps,
                    isHls = it.isHls,
                    countryCode = it.countryCode,
                    language = it.language,
                )
            },
            audiobooks = audiobooks.map {
                AudiobookSearchResult(
                    provider = parseProvider(it.provider, DirectoryProvider.LIBRIVOX),
                    title = it.title,
                    subtitle = it.subtitle,
                    artworkUrl = it.artworkUrl,
                    feedUrl = it.feedUrl,
                    archiveIdentifier = it.archiveIdentifier,
                    language = it.language,
                    totalTime = it.totalTime,
                )
            },
        )

        private fun parseProvider(name: String, fallback: DirectoryProvider): DirectoryProvider {
            return DirectoryProvider.entries.firstOrNull { it.name == name } ?: fallback
        }

        companion object {
            fun fromDomain(
                countryCode: String,
                languageCode: String,
                langKey: String,
                storedAtMs: Long,
                result: UnifiedSearchResult,
            ): ExploreCatalogCacheDto = ExploreCatalogCacheDto(
                countryCode = countryCode,
                languageCode = languageCode,
                langKey = langKey,
                storedAtMs = storedAtMs,
                podcasts = result.podcasts.map {
                    CachedPodcastDto(
                        provider = it.provider.name,
                        title = it.title,
                        subtitle = it.subtitle,
                        artworkUrl = it.artworkUrl,
                        feedUrl = it.feedUrl,
                        language = it.language,
                    )
                },
                stations = result.stations.map {
                    CachedRadioDto(
                        provider = it.provider.name,
                        title = it.title,
                        subtitle = it.subtitle,
                        artworkUrl = it.artworkUrl,
                        streamUrl = it.streamUrl,
                        codec = it.codec,
                        bitrateKbps = it.bitrateKbps,
                        isHls = it.isHls,
                        countryCode = it.countryCode,
                        language = it.language,
                    )
                },
                audiobooks = result.audiobooks.map {
                    CachedAudiobookDto(
                        provider = it.provider.name,
                        title = it.title,
                        subtitle = it.subtitle,
                        artworkUrl = it.artworkUrl,
                        feedUrl = it.feedUrl,
                        archiveIdentifier = it.archiveIdentifier,
                        language = it.language,
                        totalTime = it.totalTime,
                    )
                },
            )
        }
    }

    @Serializable
    private data class CachedPodcastDto(
        val provider: String,
        val title: String,
        val subtitle: String,
        val artworkUrl: String? = null,
        val feedUrl: String,
        val language: String = "",
    )

    @Serializable
    private data class CachedRadioDto(
        val provider: String,
        val title: String,
        val subtitle: String,
        val artworkUrl: String? = null,
        val streamUrl: String,
        val codec: String,
        val bitrateKbps: Int,
        val isHls: Boolean,
        val countryCode: String,
        val language: String = "",
    )

    @Serializable
    private data class CachedAudiobookDto(
        val provider: String,
        val title: String,
        val subtitle: String,
        val artworkUrl: String? = null,
        val feedUrl: String,
        val archiveIdentifier: String? = null,
        val language: String = "",
        val totalTime: String = "",
    )

    private data class PodcastCategorySpec(
        val itunesGenreId: Int?,
        val queryTerm: String,
        val gpodderTag: String,
    )

    private data class TimedValue<V>(
        val value: V,
        val storedAtMs: Long,
    )

    private class TtlLruCache<V>(
        private val maxEntries: Int,
        private val ttlMs: Long,
    ) {
        private val map = object : LinkedHashMap<String, TimedValue<V>>(maxEntries, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TimedValue<V>>?): Boolean {
                return size > maxEntries
            }
        }

        @Synchronized
        fun get(key: String, nowMs: Long = System.currentTimeMillis()): V? {
            val entry = map[key] ?: return null
            if (nowMs - entry.storedAtMs >= ttlMs) {
                map.remove(key)
                return null
            }
            return entry.value
        }

        @Synchronized
        fun put(key: String, value: V, nowMs: Long = System.currentTimeMillis()) {
            map[key] = TimedValue(value = value, storedAtMs = nowMs)
        }
    }

    private class ProviderCircuitBreaker(
        private val failureThreshold: Int = CIRCUIT_FAILURE_THRESHOLD,
        private val cooldownMs: Long = CIRCUIT_COOLDOWN_MS,
    ) {
        private data class State(
            val consecutiveFailures: Int = 0,
            val openUntilMs: Long = 0L,
        )

        private val states = ConcurrentHashMap<String, State>()

        fun isAvailable(providerKey: String, nowMs: Long = System.currentTimeMillis()): Boolean {
            val state = states[providerKey] ?: return true
            return nowMs >= state.openUntilMs
        }

        fun recordSuccess(providerKey: String) {
            states.remove(providerKey)
        }

        fun recordFailure(providerKey: String, nowMs: Long = System.currentTimeMillis()) {
            states.compute(providerKey) { _, current ->
                val nextFailures = (current?.consecutiveFailures ?: 0) + 1
                if (nextFailures >= failureThreshold) {
                    State(consecutiveFailures = 0, openUntilMs = nowMs + cooldownMs)
                } else {
                    State(consecutiveFailures = nextFailures, openUntilMs = current?.openUntilMs ?: 0L)
                }
            }
        }
    }

    companion object {
        private const val TIER1_TIMEOUT_MS = 4_500L
        private const val TIER2_TIMEOUT_MS = 3_000L
        private const val FAST_TIER_TIMEOUT_MS = 2_500L
        private const val FAST_MIRROR_TIMEOUT_MS = 1_800L
        private const val FAST_PODCAST_OUTER_TIMEOUT_MS = 3_800L
        private const val MAX_CACHE_ENTRIES = 24
        private const val CACHE_TTL_MS = 10 * 60_000L
        private const val FRESH_DISK_CACHE_MS = 6L * 60L * 60L * 1_000L
        private const val STALE_DISK_CACHE_MAX_MS = 24L * 60L * 60L * 1_000L
        private const val DISK_CACHE_FILE_PREFIX = "explore_catalog_cache_"
        private const val DISK_CACHE_FILE_SUFFIX = ".json"
        private const val MAX_DISK_CACHE_FILES = 3
        private const val CIRCUIT_FAILURE_THRESHOLD = 2
        private const val CIRCUIT_COOLDOWN_MS = 10 * 60_000L
        const val PREVIEW_EPISODE_LIMIT = 30

        private const val PROVIDER_ITUNES = "itunes"
        private const val PROVIDER_APPLE_CHARTS = "apple_charts"
        private const val PROVIDER_FYYD = "fyyd"
        private const val PROVIDER_GPODDER = "gpodder"
        private const val PROVIDER_PODCAST_INDEX = "podcast_index"
        private const val PROVIDER_SOMAFM = "somafm"
        private const val PROVIDER_RADIO_GARDEN = "radio_garden"
        private const val PROVIDER_LIBRIVOX = "librivox"
        private const val PROVIDER_INTERNET_ARCHIVE = "internet_archive"

        private val RADIO_BROWSER_MIRRORS = listOf(
            "https://de1.api.radio-browser.info/",
            "https://fi1.api.radio-browser.info/",
            "https://at1.api.radio-browser.info/",
            "https://nl1.api.radio-browser.info/",
        )

        private val PODCAST_CATEGORIES = mapOf(
            "technology" to PodcastCategorySpec(1318, "technology", "technology"),
            "news" to PodcastCategorySpec(1489, "news", "news"),
            "comedy" to PodcastCategorySpec(1303, "comedy", "comedy"),
            "history" to PodcastCategorySpec(1462, "history", "history"),
            "science" to PodcastCategorySpec(1315, "science", "science"),
            "society" to PodcastCategorySpec(1324, "society", "society-culture"),
        )
    }
}
