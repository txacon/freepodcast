package com.freepodcast.domain.model

import java.util.Locale

enum class DirectoryProvider {
    ITUNES,
    APPLE_CHARTS,
    FYYD,
    GPODDER,
    PODCAST_INDEX,
    RADIO_BROWSER,
    SOMAFM,
    RADIO_GARDEN,
    LIBRIVOX,
    INTERNET_ARCHIVE,
}

sealed interface DirectoryItem {
    val provider: DirectoryProvider
    val title: String
    val subtitle: String
    val artworkUrl: String?
}

data class PodcastSearchResult(
    override val provider: DirectoryProvider,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val feedUrl: String,
    val language: String = "",
) : DirectoryItem

data class RadioStationResult(
    override val provider: DirectoryProvider = DirectoryProvider.RADIO_BROWSER,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val streamUrl: String,
    val codec: String,
    val bitrateKbps: Int,
    val isHls: Boolean,
    val countryCode: String,
    val language: String = "",
) : DirectoryItem

data class AudiobookSearchResult(
    override val provider: DirectoryProvider,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val feedUrl: String,
    val archiveIdentifier: String? = null,
    val language: String = "",
    val totalTime: String = "",
) : DirectoryItem

enum class RadioQualityFilter {
    ALL,
    HQ_128,
    HIFI_192,
    MODERN_CODEC,
}

private val HQ_RADIO_CODECS = setOf("AAC", "AAC+", "OPUS", "FLAC")
private val MODERN_RADIO_CODECS = setOf("AAC", "AAC+", "OPUS", "OGG", "FLAC")

fun RadioStationResult.matchesQuality(filter: RadioQualityFilter): Boolean {
    val normalizedCodec = codec.trim().uppercase(Locale.ROOT)
    return when (filter) {
        RadioQualityFilter.ALL -> true
        RadioQualityFilter.HQ_128 ->
            bitrateKbps >= 128 || isHls || normalizedCodec in HQ_RADIO_CODECS
        RadioQualityFilter.HIFI_192 ->
            bitrateKbps >= 192 || normalizedCodec == "FLAC"
        RadioQualityFilter.MODERN_CODEC ->
            isHls || normalizedCodec in MODERN_RADIO_CODECS
    }
}
