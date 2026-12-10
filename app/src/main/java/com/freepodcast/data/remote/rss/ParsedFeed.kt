package com.freepodcast.data.remote.rss

data class ParsedFeed(
    val title: String,
    val author: String,
    val description: String,
    val websiteUrl: String?,
    val artworkUrl: String?,
    val episodes: List<ParsedEpisode>,
)

data class ParsedEpisode(
    val guid: String,
    val title: String,
    val descriptionHtml: String,
    val audioUrl: String,
    val mimeType: String,
    val durationMs: Long,
    val publishedAt: Long,
    val artworkUrl: String?,
    val chaptersUrl: String? = null,
)
