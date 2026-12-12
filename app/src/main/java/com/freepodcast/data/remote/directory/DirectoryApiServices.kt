package com.freepodcast.data.remote.directory

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Query

// --- 1. iTunes Search API (Podcasts, no auth) ---

@Serializable
data class ItunesSearchResponse(
    val results: List<ItunesPodcastDto> = emptyList(),
)

@Serializable
data class ItunesPodcastDto(
    val collectionId: Long = 0L,
    val collectionName: String = "",
    val artistName: String = "",
    val feedUrl: String? = null,
    val artworkUrl600: String? = null,
    val artworkUrl100: String? = null,
    val trackCount: Int? = null,
)

interface ItunesApiService {
    @GET("search")
    suspend fun searchPodcasts(
        @Query("term") query: String,
        @Query("country") country: String? = null,
        @Query("genreId") genreId: Int? = null,
        @Query("entity") entity: String = "podcast",
        @Query("limit") limit: Int = 20,
    ): ItunesSearchResponse

    @GET("lookup")
    suspend fun lookupPodcasts(
        @Query("id") ids: String,
    ): ItunesSearchResponse
}

// --- 1b. Apple Podcasts Top Charts RSS JSON (Podcasts, no auth) ---

@Serializable
data class AppleChartsResponse(
    val feed: AppleChartsFeed = AppleChartsFeed(),
)

@Serializable
data class AppleChartsFeed(
    val results: List<AppleChartEntry> = emptyList(),
)

@Serializable
data class AppleChartEntry(
    val id: String = "",
    val name: String = "",
    val artistName: String = "",
    val artworkUrl100: String? = null,
)

interface AppleChartsApiService {
    @GET("api/v2/{country}/podcasts/top/{limit}/podcasts.json")
    suspend fun getTopPodcasts(
        @Path("country") country: String,
        @Path("limit") limit: Int = 20,
    ): AppleChartsResponse
}

// --- 2. fyyd Open Podcast Directory (Podcasts, no auth) ---

@Serializable
data class FyydSearchResponse(
    val data: List<FyydPodcastDto> = emptyList(),
)

@Serializable
data class FyydPodcastDto(
    val title: String = "",
    val author: String? = null,
    val xmlURL: String? = null,
    val imgURL: String? = null,
    val thumbImageURL: String? = null,
    val language: String? = null,
    val ecount: Int? = null,
    val status: Int? = null,
)

interface FyydApiService {
    @GET("0.2/search/podcast")
    suspend fun searchPodcasts(
        @Query("title") query: String,
        @Query("count") limit: Int = 20,
        @Query("page") page: Int? = null,
    ): FyydSearchResponse

    @GET("0.2/feature/podcast/hot")
    suspend fun getHotPodcasts(
        @Query("count") limit: Int = 20,
        @Query("language") language: String? = null,
        @Query("page") page: Int? = null,
    ): FyydSearchResponse

    @GET("0.2/category")
    suspend fun getCategoryPodcasts(
        @Query("category_id") categoryId: Int,
        @Query("count") limit: Int = 20,
    ): FyydSearchResponse
}

// --- 2b. gPodder.net Open Podcast Directory (Podcasts, no auth) ---

@Serializable
data class GpodderPodcastDto(
    val url: String = "",
    val title: String = "",
    val author: String? = null,
    val description: String? = null,
    @SerialName("logo_url")
    val logoUrl: String? = null,
    @SerialName("scaled_logo_url")
    val scaledLogoUrl: String? = null,
    val subscribers: Int = 0,
)

interface GpodderApiService {
    @GET("search.json")
    suspend fun searchPodcasts(
        @Query("q") query: String,
    ): List<GpodderPodcastDto>

    @GET("toplist/{limit}.json")
    suspend fun getTopPodcasts(
        @Path("limit") limit: Int = 20,
    ): List<GpodderPodcastDto>

    @GET("api/2/tag/{tag}/{limit}.json")
    suspend fun getByTag(
        @Path("tag") tag: String,
        @Path("limit") limit: Int = 20,
    ): List<GpodderPodcastDto>
}

// --- 3. Podcast Index API (Podcasts + Podcast 2.0, optional free API key) ---

@Serializable
data class PodcastIndexSearchResponse(
    val feeds: List<PodcastIndexFeedDto> = emptyList(),
)

@Serializable
data class PodcastIndexFeedDto(
    val title: String = "",
    val author: String = "",
    val url: String? = null,
    val artwork: String? = null,
    val image: String? = null,
    val episodeCount: Int? = null,
    val dead: Int = 0,
)

interface PodcastIndexApiService {
    @GET("api/1.0/search/byterm")
    suspend fun searchPodcasts(
        @Query("q") query: String,
        @Query("max") max: Int = 20,
        @Header("X-Auth-Key") authKey: String,
        @Header("X-Auth-Date") authDate: String,
        @Header("Authorization") authorization: String,
    ): PodcastIndexSearchResponse
}

// --- 4. Radio-Browser Open API (Live Internet Radio, no auth) ---

@Serializable
data class RadioBrowserStationDto(
    val name: String = "",
    @SerialName("url_resolved")
    val urlResolved: String = "",
    val url: String = "",
    val favicon: String = "",
    val tags: String = "",
    val countrycode: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val hls: Int = 0,
    val lastcheckok: Int = 0,
    val language: String = "",
)

interface RadioBrowserApiService {
    @GET("json/stations/search")
    suspend fun searchStations(
        @Query("name") query: String,
        @Query("language") language: String? = null,
        @Query("limit") limit: Int = 25,
        @Query("offset") offset: Int = 0,
        @Query("bitrateMin") bitrateMin: Int? = null,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "clickcount",
        @Query("reverse") reverse: Boolean = true,
    ): List<RadioBrowserStationDto>

    @GET("json/stations/search")
    suspend fun browseStations(
        @Query("countrycode") countryCode: String? = null,
        @Query("tag") tag: String? = null,
        @Query("language") language: String? = null,
        @Query("limit") limit: Int = 30,
        @Query("offset") offset: Int = 0,
        @Query("bitrateMin") bitrateMin: Int? = null,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "clickcount",
        @Query("reverse") reverse: Boolean = true,
    ): List<RadioBrowserStationDto>

    @GET("json/stations/topvote")
    suspend fun getTopStations(
        @Query("limit") limit: Int = 30,
        @Query("offset") offset: Int = 0,
        @Query("bitrateMin") bitrateMin: Int? = null,
        @Query("hidebroken") hideBroken: Boolean = true,
    ): List<RadioBrowserStationDto>
}

// --- 5. SomaFM Open Radio Directory (Live Internet Radio, no auth) ---

@Serializable
data class SomaFmChannelsResponse(
    val channels: List<SomaFmChannelDto> = emptyList(),
)

@Serializable
data class SomaFmChannelDto(
    val id: String = "",
    val title: String = "",
    val genre: String = "",
    val description: String = "",
    val image: String? = null,
    val xlimage: String? = null,
)

interface SomaFmApiService {
    @GET("channels.json")
    suspend fun getChannels(): SomaFmChannelsResponse
}

// --- 6. Radio Garden Public Search API (Live Internet Radio, no auth) ---

@Serializable
data class RadioGardenSearchResponse(
    val hits: RadioGardenHits = RadioGardenHits(),
)

@Serializable
data class RadioGardenHits(
    val hits: List<RadioGardenHit> = emptyList(),
)

@Serializable
data class RadioGardenHit(
    @SerialName("_source")
    val source: RadioGardenSource = RadioGardenSource(),
)

@Serializable
data class RadioGardenSource(
    val type: String = "",
    val title: String = "",
    val subtitle: String = "",
    val url: String = "",
    val code: String = "",
)

interface RadioGardenApiService {
    @GET("api/search")
    suspend fun search(
        @Query("q") query: String,
    ): RadioGardenSearchResponse
}

// --- 7. LibriVox Open Audiobook API (Public-domain Audiobooks, no auth) ---

@Serializable
data class LibriVoxResponse(
    val books: List<LibriVoxBookDto> = emptyList(),
)

@Serializable
data class LibriVoxBookDto(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    @SerialName("url_rss")
    val urlRss: String? = null,
    @SerialName("url_iarchive")
    val urlIarchive: String? = null,
    val language: String = "",
    val totaltime: String = "",
    @SerialName("num_sections")
    val numSections: String? = null,
    val authors: List<LibriVoxAuthorDto> = emptyList(),
)

@Serializable
data class LibriVoxAuthorDto(
    @SerialName("first_name")
    val firstName: String = "",
    @SerialName("last_name")
    val lastName: String = "",
)

interface LibriVoxApiService {
    @GET("api/feed/audiobooks")
    suspend fun getAudiobooks(
        @Query("title") title: String? = null,
        @Query("limit") limit: Int = 25,
        @Query("offset") offset: Int = 0,
        @Query("format") format: String = "json",
        @Query("extended") extended: Int = 1,
    ): LibriVoxResponse
}

// --- 8. Internet Archive Open Audio API (Public-domain Audiobooks, no auth) ---

@Serializable
data class ArchiveSearchResponse(
    val response: ArchiveSearchBody = ArchiveSearchBody(),
)

@Serializable
data class ArchiveSearchBody(
    val docs: List<ArchiveSearchDocDto> = emptyList(),
)

@Serializable
data class ArchiveSearchDocDto(
    val identifier: String = "",
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val language: JsonElement? = null,
    val downloads: Long = 0L,
)

@Serializable
data class ArchiveMetadataResponse(
    val metadata: ArchiveItemMetadata = ArchiveItemMetadata(),
    val files: List<ArchiveFileDto> = emptyList(),
)

@Serializable
data class ArchiveItemMetadata(
    val identifier: String = "",
    val title: JsonElement? = null,
    val creator: JsonElement? = null,
    val description: JsonElement? = null,
    val language: JsonElement? = null,
)

@Serializable
data class ArchiveFileDto(
    val name: String = "",
    val format: String = "",
    val title: String? = null,
    val track: String? = null,
    val length: String? = null,
    val size: String? = null,
)

fun JsonElement?.firstArchiveString(): String = when (this) {
    null, is JsonNull -> ""
    is JsonPrimitive -> contentOrNull?.trim().orEmpty()
    is JsonArray -> firstNotNullOfOrNull { element ->
        (element as? JsonPrimitive)
            ?.takeUnless { it is JsonNull }
            ?.contentOrNull
            ?.trim()
            ?.takeIf(String::isNotEmpty)
    }.orEmpty()
    else -> ""
}

interface ArchiveApiService {
    @GET("advancedsearch.php")
    suspend fun searchAudiobooks(
        @Query("q") query: String,
        @Query("output") output: String = "json",
        @Query("rows") rows: Int = 20,
        @Query("page") page: Int = 1,
        @Query("fl[]") fields: List<String> = listOf("identifier", "title", "creator", "language", "downloads"),
        @Query("sort[]") sort: String = "downloads desc",
    ): ArchiveSearchResponse

    @GET("metadata/{identifier}")
    suspend fun getMetadata(
        @Path("identifier") identifier: String,
    ): ArchiveMetadataResponse
}
