package com.freepodcast.data.remote.directory

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

// --- 1. iTunes Search API (Podcasts, no auth) ---

@Serializable
data class ItunesSearchResponse(
    val results: List<ItunesPodcastDto> = emptyList(),
)

@Serializable
data class ItunesPodcastDto(
    val collectionName: String = "",
    val artistName: String = "",
    val feedUrl: String? = null,
    val artworkUrl600: String? = null,
    val artworkUrl100: String? = null,
)

interface ItunesApiService {
    @GET("search")
    suspend fun searchPodcasts(
        @Query("term") query: String,
        @Query("entity") entity: String = "podcast",
        @Query("limit") limit: Int = 20,
    ): ItunesSearchResponse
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
)

interface FyydApiService {
    @GET("0.2/search/podcast")
    suspend fun searchPodcasts(
        @Query("title") query: String,
        @Query("count") limit: Int = 20,
    ): FyydSearchResponse

    @GET("0.2/feature/podcast/hot")
    suspend fun getHotPodcasts(
        @Query("count") limit: Int = 20,
    ): FyydSearchResponse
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
)

interface RadioBrowserApiService {
    @GET("json/stations/search")
    suspend fun searchStations(
        @Query("name") query: String,
        @Query("limit") limit: Int = 25,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "clickcount",
        @Query("reverse") reverse: Boolean = true,
    ): List<RadioBrowserStationDto>

    @GET("json/stations/search")
    suspend fun browseStations(
        @Query("countrycode") countryCode: String? = null,
        @Query("tag") tag: String? = null,
        @Query("limit") limit: Int = 30,
        @Query("hidebroken") hideBroken: Boolean = true,
        @Query("order") order: String = "clickcount",
        @Query("reverse") reverse: Boolean = true,
    ): List<RadioBrowserStationDto>

    @GET("json/stations/topvote")
    suspend fun getTopStations(
        @Query("limit") limit: Int = 30,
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
