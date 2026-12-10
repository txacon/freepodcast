package com.freepodcast.data.remote.directory

import android.content.Context
import com.freepodcast.core.network.OkHttpFactory
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.decodeFromStream

@Serializable
private data class DefaultCatalogPayload(
    val version: Int = 1,
    val podcasts: List<DefaultPodcastSeed> = emptyList(),
    val radios: List<DefaultRadioSeed> = emptyList(),
)

@Serializable
private data class DefaultPodcastSeed(
    val title: String,
    val subtitle: String = "",
    val feedUrl: String,
    val artworkUrl: String? = null,
)

@Serializable
private data class DefaultRadioSeed(
    val title: String,
    val subtitle: String = "",
    val streamUrl: String,
    val artworkUrl: String? = null,
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val isHls: Boolean = false,
    val countryCode: String = "",
)

data class LoadedStarterCatalog(
    val podcasts: List<PodcastSearchResult>,
    val stations: List<RadioStationResult>,
)

/**
 * Lazily parses `assets/default_catalog.json` once and caches the decoded starter feeds/stations
 * in memory, avoiding DEX string bloat while keeping default sources cleanly editable.
 */
object DefaultDirectoryCatalog {

    private const val ASSET_FILE = "default_catalog.json"

    @Volatile
    private var cached: LoadedStarterCatalog? = null

    @OptIn(ExperimentalSerializationApi::class)
    fun get(context: Context): LoadedStarterCatalog {
        return cached ?: synchronized(this) {
            cached ?: runCatching {
                val payload = context.applicationContext.assets.open(ASSET_FILE).use { stream ->
                    OkHttpFactory.json.decodeFromStream<DefaultCatalogPayload>(stream)
                }
                LoadedStarterCatalog(
                    podcasts = payload.podcasts.map {
                        PodcastSearchResult(
                            provider = DirectoryProvider.BUILTIN,
                            title = it.title,
                            subtitle = it.subtitle,
                            artworkUrl = it.artworkUrl,
                            feedUrl = it.feedUrl,
                        )
                    },
                    stations = payload.radios.map {
                        RadioStationResult(
                            provider = DirectoryProvider.BUILTIN,
                            title = it.title,
                            subtitle = it.subtitle,
                            artworkUrl = it.artworkUrl,
                            streamUrl = it.streamUrl,
                            codec = it.codec,
                            bitrateKbps = it.bitrateKbps,
                            isHls = it.isHls,
                            countryCode = it.countryCode,
                        )
                    },
                )
            }.getOrElse {
                LoadedStarterCatalog(emptyList(), emptyList())
            }.also { cached = it }
        }
    }
}
