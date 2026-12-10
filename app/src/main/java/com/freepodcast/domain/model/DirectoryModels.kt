package com.freepodcast.domain.model

enum class DirectoryProvider {
    BUILTIN,
    ITUNES,
    FYYD,
    PODCAST_INDEX,
    RADIO_BROWSER,
    SOMAFM,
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
) : DirectoryItem
