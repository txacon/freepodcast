package com.freepodcast.data.remote.directory

import android.content.Context
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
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
 * Aggregates multiple open Podcast & Radio directories (iTunes, fyyd, optional Podcast Index,
 * and Radio-Browser) over a single shared [OkHttpFactory] client.
 *
 * Queries run concurrently inside [supervisorScope] so one slow or unreachable provider
 * never blocks results from the others, and duplicates are merged by normalized feed/stream URL.
 */
class UnifiedDirectoryRepository(
    context: Context,
    private val podcastIndexCredentials: PodcastIndexCredentials? = null,
) {
    private val sharedClient = OkHttpFactory.getClient(context)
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

    suspend fun searchAll(query: String): UnifiedSearchResult = coroutineScope {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@coroutineScope UnifiedSearchResult(emptyList(), emptyList())

        val podcastsDeferred = async { searchPodcasts(trimmed) }
        val stationsDeferred = async { searchRadioStations(trimmed) }

        UnifiedSearchResult(
            podcasts = podcastsDeferred.await(),
            stations = stationsDeferred.await(),
        )
    }

    suspend fun searchPodcasts(query: String): List<PodcastSearchResult> = supervisorScope {
        val itunesTask = async {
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
        }

        val fyydTask = async {
            runCatching {
                fyydApi.searchPodcasts(query).data.mapNotNull { dto ->
                    val feed = dto.xmlURL?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    PodcastSearchResult(
                        provider = DirectoryProvider.FYYD,
                        title = dto.title,
                        subtitle = dto.author.orEmpty(),
                        artworkUrl = dto.imgURL?.takeIf { it.isNotBlank() },
                        feedUrl = feed,
                    )
                }
            }.getOrDefault(emptyList())
        }

        val podcastIndexTask = async {
            val creds = podcastIndexCredentials ?: return@async emptyList()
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
        }

        // Priority order when deduplicating: Podcast Index (2.0 tags) -> iTunes -> fyyd
        val combined = podcastIndexTask.await() + itunesTask.await() + fyydTask.await()
        combined.distinctBy { normalizeFeedKey(it.feedUrl) }
    }

    suspend fun searchRadioStations(query: String): List<RadioStationResult> {
        return runCatching {
            radioBrowserApi.searchStations(query)
                .asSequence()
                .filter { it.lastcheckok == 1 }
                .mapNotNull { dto ->
                    val stream = dto.urlResolved.ifBlank { dto.url }.trim()
                    if (stream.isEmpty()) return@mapNotNull null
                    RadioStationResult(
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
                .distinctBy { normalizeFeedKey(it.streamUrl) }
                .toList()
        }.getOrDefault(emptyList())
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
}
