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

data class PodcastIndexCredentials(
    val apiKey: String,
    val apiSecret: String,
)

data class UnifiedSearchResult(
    val podcasts: List<PodcastSearchResult>,
    val stations: List<RadioStationResult>,
)

/**
 * Aggregates multiple open Podcast & Radio directories (declarative `assets/default_catalog.json`,
 * fyyd, iTunes, optional Podcast Index, Radio-Browser with multi-mirror failover, and SomaFM)
 * over one shared [OkHttpFactory] client.
 */
class UnifiedDirectoryRepository(
    context: Context,
    private val podcastIndexCredentials: PodcastIndexCredentials? = null,
) {
    private val appContext = context.applicationContext
    private val sharedClient = OkHttpFactory.getClient(appContext)
    private val converterFactory: Converter.Factory =
        OkHttpFactory.json.asConverterFactory("application/json".toMediaType())

    @Volatile
    private var cachedSomaFm: List<RadioStationResult>? = null

    private val itunesApi: ItunesApiService by lazy {
        createService("https://itunes.apple.com/", ItunesApiService::class.java)
    }
    private val fyydApi: FyydApiService by lazy {
        createService("https://api.fyyd.de/", FyydApiService::class.java)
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

    /**
     * Loads the default featured catalog from open directories (fyyd hot podcasts with iTunes
     * fallback + Radio-Browser top-voted streams + SomaFM channels), always backed by
     * `assets/default_catalog.json`.
     */
    suspend fun loadDefaultCatalog(): UnifiedSearchResult = supervisorScope {
        val starter = withContext(Dispatchers.IO) { DefaultDirectoryCatalog.get(appContext) }
        val hotPodcastsTask = async {
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    fyydApi.getHotPodcasts(limit = 20).data.mapNotNull(::mapFyydDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
        }
        val topRadiosTask = async {
            fetchRadioBrowserWithFailover { it.getTopStations(limit = 30) }
        }
        val somaFmTask = async {
            getSomaFmStations()
        }

        val featuredPodcasts = hotPodcastsTask.await().ifEmpty {
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    itunesApi.searchPodcasts("technology", limit = 10)
                        .results
                        .mapNotNull(::mapItunesDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val podcasts = (starter.podcasts + featuredPodcasts)
            .distinctBy { normalizeFeedKey(it.feedUrl) }
        val stations = (starter.stations + topRadiosTask.await() + somaFmTask.await())
            .distinctBy { normalizeFeedKey(it.streamUrl) }

        UnifiedSearchResult(podcasts = podcasts, stations = stations)
    }

    suspend fun searchAll(query: String): UnifiedSearchResult = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@coroutineScope loadDefaultCatalog()

        val podcastsDeferred = async { searchPodcasts(trimmed) }
        val stationsDeferred = async { searchRadioStations(trimmed) }

        UnifiedSearchResult(
            podcasts = podcastsDeferred.await(),
            stations = stationsDeferred.await(),
        )
    }

    suspend fun searchPodcasts(query: String): List<PodcastSearchResult> = supervisorScope {
        val starter = withContext(Dispatchers.IO) { DefaultDirectoryCatalog.get(appContext) }

        val itunesTask = async {
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    itunesApi.searchPodcasts(query).results.mapNotNull(::mapItunesDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val fyydTask = async {
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    fyydApi.searchPodcasts(query).data.mapNotNull(::mapFyydDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val podcastIndexTask = async {
            val creds = podcastIndexCredentials ?: return@async emptyList()
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    val epochSec = (System.currentTimeMillis() / 1_000L).toString()
                    val authHash = sha1Hex("${creds.apiKey}${creds.apiSecret}$epochSec")
                    podcastIndexApi.searchPodcasts(
                        query = query,
                        authKey = creds.apiKey,
                        authDate = epochSec,
                        authorization = authHash,
                    ).feeds.mapNotNull { dto ->
                        val feed = dto.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        PodcastSearchResult(
                            provider = DirectoryProvider.PODCAST_INDEX,
                            title = dto.title,
                            subtitle = dto.author,
                            artworkUrl = dto.artwork?.ifBlank { null } ?: dto.image?.ifBlank { null },
                            feedUrl = feed,
                        )
                    }
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val localMatches = starter.podcasts.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.subtitle.contains(query, ignoreCase = true)
        }

        val combined = localMatches + podcastIndexTask.await() + itunesTask.await() + fyydTask.await()
        combined.distinctBy { normalizeFeedKey(it.feedUrl) }
    }

    suspend fun searchRadioStations(query: String): List<RadioStationResult> = supervisorScope {
        val starterTask = async(Dispatchers.IO) { DefaultDirectoryCatalog.get(appContext) }
        val remoteTask = async {
            fetchRadioBrowserWithFailover { it.searchStations(query) }
        }
        val somaFmTask = async {
            getSomaFmStations().filter { matchesStationQuery(it, query) }
        }

        val localMatches = starterTask.await().stations.filter { matchesStationQuery(it, query) }

        (localMatches + remoteTask.await() + somaFmTask.await())
            .distinctBy { normalizeFeedKey(it.streamUrl) }
    }

    /**
     * Browses live radio stations filtered by optional ISO [countryCode] and/or genre [tag],
     * using Radio-Browser failover and merging matching SomaFM stations.
     */
    suspend fun browseRadioStations(
        countryCode: String? = null,
        tag: String? = null,
    ): List<RadioStationResult> = supervisorScope {
        val normalizedCountry = countryCode?.trim()?.takeIf { it.isNotEmpty() }?.uppercase()
        val normalizedTag = tag?.trim()?.takeIf { it.isNotEmpty() }?.lowercase()

        val remoteTask = async {
            fetchRadioBrowserWithFailover { api ->
                api.browseStations(
                    countryCode = normalizedCountry,
                    tag = normalizedTag,
                )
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

        (remoteTask.await() + somaFmTask.await())
            .distinctBy { normalizeFeedKey(it.streamUrl) }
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

    private suspend fun fetchRadioBrowserWithFailover(
        block: suspend (RadioBrowserApiService) -> List<RadioBrowserStationDto>,
    ): List<RadioStationResult> {
        for (api in radioBrowserApis) {
            val stations = withTimeoutOrNull(RADIO_MIRROR_TIMEOUT_MS) {
                runCatching {
                    block(api).mapNotNull(::mapRadioDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
            if (stations.isNotEmpty()) {
                return stations
            }
        }
        return emptyList()
    }

    private suspend fun getSomaFmStations(): List<RadioStationResult> {
        cachedSomaFm?.let { return it }
        val stations = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
            runCatching {
                somaFmApi.getChannels().channels.mapNotNull(::mapSomaFmDto)
            }.getOrDefault(emptyList())
        }.orEmpty()
        if (stations.isNotEmpty()) {
            cachedSomaFm = stations
        }
        return stations
    }

    private fun matchesStationQuery(station: RadioStationResult, query: String): Boolean {
        return station.title.contains(query, ignoreCase = true) ||
            station.subtitle.contains(query, ignoreCase = true)
    }

    private fun mapItunesDto(dto: ItunesPodcastDto): PodcastSearchResult? {
        val feed = dto.feedUrl?.takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.ITUNES,
            title = dto.collectionName,
            subtitle = dto.artistName,
            artworkUrl = dto.artworkUrl600 ?: dto.artworkUrl100,
            feedUrl = feed,
        )
    }

    private fun mapFyydDto(dto: FyydPodcastDto): PodcastSearchResult? {
        val feed = dto.xmlURL?.takeIf { it.isNotBlank() } ?: return null
        return PodcastSearchResult(
            provider = DirectoryProvider.FYYD,
            title = dto.title,
            subtitle = dto.author.orEmpty(),
            artworkUrl = dto.imgURL?.ifBlank { null } ?: dto.thumbImageURL?.ifBlank { null },
            feedUrl = feed,
        )
    }

    private fun mapRadioDto(dto: RadioBrowserStationDto): RadioStationResult? {
        if (dto.lastcheckok != 1) return null
        val stream = dto.urlResolved.ifBlank { dto.url }.trim()
        if (stream.isEmpty()) return null
        return RadioStationResult(
            title = dto.name.trim(),
            subtitle = listOfNotNull(
                dto.codec.takeIf { it.isNotBlank() },
                dto.bitrate.takeIf { it > 0 }?.let { "${it}kbps" },
                dto.countrycode.takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            artworkUrl = dto.favicon.takeIf { it.isNotBlank() },
            streamUrl = stream,
            codec = dto.codec,
            bitrateKbps = dto.bitrate,
            isHls = dto.hls == 1,
            countryCode = dto.countrycode,
        )
    }

    private fun mapSomaFmDto(dto: SomaFmChannelDto): RadioStationResult? {
        if (dto.id.isBlank() || dto.title.isBlank()) return null
        return RadioStationResult(
            provider = DirectoryProvider.SOMAFM,
            title = "SomaFM: ${dto.title}",
            subtitle = "AAC · 128kbps · ${dto.genre.replace('|', ' ')}",
            artworkUrl = dto.xlimage?.ifBlank { null } ?: dto.image?.ifBlank { null },
            streamUrl = "https://ice2.somafm.com/${dto.id}-128-aac",
            codec = "AAC",
            bitrateKbps = 128,
            isHls = false,
            countryCode = "US",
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

    private fun normalizeFeedKey(url: String): String {
        return url.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .lowercase()
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PROVIDER_TIMEOUT_MS = 6_000L
        private const val RADIO_MIRROR_TIMEOUT_MS = 4_500L
        private const val PREVIEW_EPISODE_LIMIT = 30
        private val RADIO_BROWSER_MIRRORS = listOf(
            "https://de1.api.radio-browser.info/",
            "https://fi1.api.radio-browser.info/",
            "https://at1.api.radio-browser.info/",
        )
    }
}
