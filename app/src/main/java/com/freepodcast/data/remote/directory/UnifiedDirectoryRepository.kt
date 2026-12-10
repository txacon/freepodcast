package com.freepodcast.data.remote.directory

import android.content.Context
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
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
 * fyyd, iTunes, optional Podcast Index, and Radio-Browser) over one shared [OkHttpFactory] client.
 */
class UnifiedDirectoryRepository(
    context: Context,
    private val podcastIndexCredentials: PodcastIndexCredentials? = null,
) {
    private val appContext = context.applicationContext
    private val sharedClient = OkHttpFactory.getClient(appContext)
    private val converterFactory: Converter.Factory =
        OkHttpFactory.json.asConverterFactory("application/json".toMediaType())

    private val itunesApi: ItunesApiService by lazy {
        createService("https://itunes.apple.com/", ItunesApiService::class.java)
    }
    private val fyydApi: FyydApiService by lazy {
        createService("https://api.fyyd.de/", FyydApiService::class.java)
    }
    private val podcastIndexApi: PodcastIndexApiService by lazy {
        createService("https://api.podcastindex.org/", PodcastIndexApiService::class.java)
    }
    private val radioBrowserApi: RadioBrowserApiService by lazy {
        createService("https://de1.api.radio-browser.info/", RadioBrowserApiService::class.java)
    }

    /**
     * Loads the default featured catalog from open directories (fyyd hot podcasts +
     * Radio-Browser top-voted streams), always backed by `assets/default_catalog.json`.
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
            withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                runCatching {
                    radioBrowserApi.getTopStations(limit = 30).mapNotNull(::mapRadioDto)
                }.getOrDefault(emptyList())
            }.orEmpty()
        }

        val podcasts = (starter.podcasts + hotPodcastsTask.await())
            .distinctBy { normalizeFeedKey(it.feedUrl) }
        val stations = (starter.stations + topRadiosTask.await())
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
                    itunesApi.searchPodcasts(query).results.mapNotNull { dto ->
                        val feed = dto.feedUrl?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        PodcastSearchResult(
                            provider = DirectoryProvider.ITUNES,
                            title = dto.collectionName,
                            subtitle = dto.artistName,
                            artworkUrl = dto.artworkUrl600 ?: dto.artworkUrl100,
                            feedUrl = feed,
                        )
                    }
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

    suspend fun searchRadioStations(query: String): List<RadioStationResult> {
        val starter = withContext(Dispatchers.IO) { DefaultDirectoryCatalog.get(appContext) }
        val localMatches = starter.stations.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.subtitle.contains(query, ignoreCase = true)
        }
        val remoteMatches = withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
            runCatching {
                radioBrowserApi.searchStations(query).mapNotNull(::mapRadioDto)
            }.getOrDefault(emptyList())
        }.orEmpty()

        return (localMatches + remoteMatches).distinctBy { normalizeFeedKey(it.streamUrl) }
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
    }
}
