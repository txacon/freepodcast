package com.freepodcast.data.remote.directory

import android.content.Context
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import retrofit2.Converter
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class PodcastIndexCredentials(
    val apiKey: String,
    val apiSecret: String,
)

data class UnifiedSearchResult(
    val podcasts: List<PodcastSearchResult>,
    val stations: List<RadioStationResult>,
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
    private val sharedClient = OkHttpFactory.getClient(appContext)
    private val converterFactory: Converter.Factory =
        OkHttpFactory.json.asConverterFactory("application/json".toMediaType())

    private val podcastCache = TtlLruCache<List<PodcastSearchResult>>(MAX_CACHE_ENTRIES, CACHE_TTL_MS)
    private val radioCache = TtlLruCache<List<RadioStationResult>>(MAX_CACHE_ENTRIES, CACHE_TTL_MS)
    private val circuitBreaker = ProviderCircuitBreaker()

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

    /**
     * Loads the featured catalog directly from live open directories (Apple Top Charts, fyyd hot,
     * gPodder toplist, Radio-Browser top stations, and SomaFM channels).
     */
    suspend fun loadDefaultCatalog(
        countryCode: String = Locale.getDefault().country,
        languageCode: String = Locale.getDefault().language,
    ): UnifiedSearchResult = supervisorScope {
        val podcastsTask = async {
            browsePodcasts(
                categoryTag = null,
                countryCode = countryCode,
                languageCode = languageCode,
            )
        }
        val stationsTask = async {
            browseRadioStations(
                countryCode = null,
                tag = null,
            )
        }

        UnifiedSearchResult(
            podcasts = podcastsTask.await(),
            stations = stationsTask.await(),
        )
    }

    suspend fun searchAll(
        query: String,
        countryCode: String = Locale.getDefault().country,
    ): UnifiedSearchResult = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@coroutineScope loadDefaultCatalog(countryCode = countryCode)

        val podcastsDeferred = async { searchPodcasts(trimmed, countryCode = countryCode) }
        val stationsDeferred = async { searchRadioStations(trimmed, deviceCountryCode = countryCode) }

        UnifiedSearchResult(
            podcasts = podcastsDeferred.await(),
            stations = stationsDeferred.await(),
        )
    }

    suspend fun searchPodcasts(
        query: String,
        countryCode: String = Locale.getDefault().country,
    ): List<PodcastSearchResult> = supervisorScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@supervisorScope browsePodcasts(categoryTag = null, countryCode = countryCode)
        }

        val normalizedCountry = normalizeCountryCode(countryCode)
        val cacheKey = "search:${trimmed.lowercase(Locale.ROOT)}:$normalizedCountry"
        podcastCache.get(cacheKey)?.let { return@supervisorScope it }

        val itunesTask = async {
            callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
                itunesApi.searchPodcasts(
                    query = trimmed,
                    country = normalizedCountry,
                    limit = 20,
                ).results.mapNotNull(::mapItunesDto)
            }.orEmpty()
        }

        val fyydTask = async {
            callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                fyydApi.searchPodcasts(query = trimmed, limit = 20)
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
            val creds = podcastIndexCredentials ?: return@async emptyList()
            callProvider(PROVIDER_PODCAST_INDEX, TIER1_TIMEOUT_MS) {
                val epochSec = (System.currentTimeMillis() / 1_000L).toString()
                val authHash = sha1Hex("${creds.apiKey}${creds.apiSecret}$epochSec")
                podcastIndexApi.searchPodcasts(
                    query = trimmed,
                    authKey = creds.apiKey,
                    authDate = epochSec,
                    authorization = authHash,
                ).feeds.mapNotNull { dto ->
                    val feed = dto.url?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    PodcastSearchResult(
                        provider = DirectoryProvider.PODCAST_INDEX,
                        title = dto.title.trim(),
                        subtitle = dto.author.trim(),
                        artworkUrl = dto.artwork?.ifBlank { null } ?: dto.image?.ifBlank { null },
                        feedUrl = feed,
                    )
                }
            }.orEmpty()
        }

        val candidates = buildList {
            addPodcastCandidates(podcastIndexTask.await())
            addPodcastCandidates(itunesTask.await())
            addPodcastCandidates(fyydTask.await())
            addPodcastCandidates(gpodderTask.await())
        }

        val ranked = DirectoryRanker.mergeAndRankPodcasts(candidates = candidates, query = trimmed)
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
    ): List<PodcastSearchResult> = supervisorScope {
        val normalizedTag = categoryTag?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val normalizedCountry = normalizeCountryCode(countryCode ?: Locale.getDefault().country)
        val normalizedLanguage = (languageCode ?: Locale.getDefault().language)
            .trim()
            .lowercase(Locale.ROOT)
            .takeIf { it.length == 2 }

        val cacheKey = "browse:${normalizedTag ?: "top"}:$normalizedCountry:${normalizedLanguage.orEmpty()}"
        podcastCache.get(cacheKey)?.let { return@supervisorScope it }

        val candidates = when (normalizedTag) {
            null -> {
                val appleTask = async { fetchAppleTopPodcasts(normalizedCountry, limit = 20) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = 20, language = normalizedLanguage)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getTopPodcasts(limit = 20)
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
                val appleTask = async { fetchAppleTopPodcasts(normalizedCountry, limit = 25) }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.getHotPodcasts(limit = 25, language = normalizedLanguage)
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
                            country = normalizedCountry,
                            genreId = spec.itunesGenreId,
                            limit = 20,
                        ).results.mapNotNull(::mapItunesDto)
                    }.orEmpty()
                }
                val fyydTask = async {
                    callProvider(PROVIDER_FYYD, TIER1_TIMEOUT_MS) {
                        fyydApi.searchPodcasts(query = spec.queryTerm, limit = 20)
                            .data
                            .mapNotNull(::mapFyydDto)
                    }.orEmpty()
                }
                val gpodderTask = async {
                    callProvider(PROVIDER_GPODDER, TIER2_TIMEOUT_MS) {
                        gpodderApi.getByTag(tag = spec.gpodderTag, limit = 20)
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

        val ranked = DirectoryRanker.mergeAndRankPodcasts(candidates = candidates)
        if (ranked.isNotEmpty()) {
            podcastCache.put(cacheKey, ranked)
        }
        ranked
    }

    suspend fun searchRadioStations(
        query: String,
        deviceCountryCode: String = Locale.getDefault().country,
    ): List<RadioStationResult> = supervisorScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@supervisorScope browseRadioStations()

        val normalizedDeviceCountry = normalizeCountryCode(deviceCountryCode)
        val cacheKey = "radio_search:${trimmed.lowercase(Locale.ROOT)}:$normalizedDeviceCountry"
        radioCache.get(cacheKey)?.let { return@supervisorScope it }

        val radioBrowserTask = async {
            fetchRadioBrowserWithFailover { it.searchStations(query = trimmed) }
        }
        val somaFmTask = async {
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
    ): List<RadioStationResult> = supervisorScope {
        val normalizedCountry = countryCode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.ROOT)
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.ROOT)
        val deviceCountry = normalizedCountry ?: normalizeCountryCode(Locale.getDefault().country)

        val cacheKey = "radio_browse:${normalizedCountry.orEmpty()}:${normalizedTag.orEmpty()}:$deviceCountry"
        radioCache.get(cacheKey)?.let { return@supervisorScope it }

        val radioBrowserTask = async {
            fetchRadioBrowserWithFailover { api ->
                if (normalizedCountry == null && normalizedTag == null) {
                    api.getTopStations(limit = 30)
                } else {
                    api.browseStations(
                        countryCode = normalizedCountry,
                        tag = normalizedTag,
                    )
                }
            }
        }
        val somaFmTask = async {
            val countryMatches = normalizedCountry == null || normalizedCountry == "US"
            if (!countryMatches) return@async emptyList()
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
        )
        if (ranked.isNotEmpty()) {
            radioCache.put(cacheKey, ranked)
        }
        ranked
    }

    /**
     * Fetches and parses a podcast RSS feed for preview via [sharedClient] (populating OkHttp's
     * disk cache for instant subsequent subscriptions), capping returned episodes to
     * [PREVIEW_EPISODE_LIMIT].
     */
    suspend fun fetchPodcastPreview(feedUrl: String): Result<ParsedFeed> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = feedUrl.trim()
            require(
                cleanUrl.startsWith("http://", ignoreCase = true) ||
                    cleanUrl.startsWith("https://", ignoreCase = true),
            ) {
                "Invalid RSS feed URL"
            }
            val request = Request.Builder().url(cleanUrl).build()
            sharedClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} al leer el feed")
                }
                val bodyStream = response.body?.byteStream() ?: error("Feed RSS vacío")
                val parsed = bodyStream.use { RssFeedParser.parse(it) }
                if (parsed.episodes.size > PREVIEW_EPISODE_LIMIT) {
                    parsed.copy(episodes = parsed.episodes.take(PREVIEW_EPISODE_LIMIT))
                } else {
                    parsed
                }
            }
        }.onFailure { if (it is CancellationException) throw it }
    }

    private suspend fun fetchAppleTopPodcasts(
        countryCode: String,
        limit: Int = 20,
    ): List<PodcastSearchResult> {
        val country = normalizeCountryCode(countryCode).lowercase(Locale.ROOT)
        val entries = callProvider(PROVIDER_APPLE_CHARTS, TIER1_TIMEOUT_MS) {
            appleChartsApi.getTopPodcasts(country = country, limit = limit).feed.results
        }.orEmpty()
        if (entries.isEmpty()) return emptyList()

        val ids = entries.mapNotNull { it.id.trim().takeIf(String::isNotEmpty) }
        if (ids.isEmpty()) return emptyList()

        val lookupResults = callProvider(PROVIDER_ITUNES, TIER1_TIMEOUT_MS) {
            itunesApi.lookupPodcasts(ids = ids.joinToString(",")).results
        }.orEmpty()
        if (lookupResults.isEmpty()) return emptyList()

        val byId = lookupResults.associateBy { it.collectionId.toString() }
        val mapped = ArrayList<PodcastSearchResult>(entries.size)
        for (entry in entries) {
            val dto = byId[entry.id.trim()] ?: continue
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
            }.orEmpty()
            if (stations.isNotEmpty()) {
                return stations
            }
        }
        return emptyList()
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

    private fun mapItunesDto(dto: ItunesPodcastDto): PodcastSearchResult? {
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
        val feed = dto.xmlURL?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val title = dto.title.trim().takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.FYYD,
            title = title,
            subtitle = dto.author?.trim().orEmpty(),
            artworkUrl = dto.imgURL?.ifBlank { null } ?: dto.thumbImageURL?.ifBlank { null },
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

    private fun <T> createService(baseUrl: String, serviceClass: Class<T>): T {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(sharedClient)
            .addConverterFactory(converterFactory)
            .build()
            .create(serviceClass)
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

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
        private const val MAX_CACHE_ENTRIES = 24
        private const val CACHE_TTL_MS = 10 * 60_000L
        private const val CIRCUIT_FAILURE_THRESHOLD = 2
        private const val CIRCUIT_COOLDOWN_MS = 10 * 60_000L
        private const val PREVIEW_EPISODE_LIMIT = 30

        private const val PROVIDER_ITUNES = "itunes"
        private const val PROVIDER_APPLE_CHARTS = "apple_charts"
        private const val PROVIDER_FYYD = "fyyd"
        private const val PROVIDER_GPODDER = "gpodder"
        private const val PROVIDER_PODCAST_INDEX = "podcast_index"
        private const val PROVIDER_SOMAFM = "somafm"
        private const val PROVIDER_RADIO_GARDEN = "radio_garden"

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
