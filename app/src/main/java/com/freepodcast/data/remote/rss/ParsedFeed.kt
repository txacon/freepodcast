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

data class ParsedChannelHeader(
    val title: String,
    val author: String,
    val description: String,
    val websiteUrl: String? = null,
    val artworkUrl: String? = null,
)

data class RssParseOptions(
    val maxEpisodes: Int = 250,
    val batchSize: Int = 64,
    val maxDescriptionChars: Int = 30_720,
    val includeDescription: Boolean = true,
    val stopOnKnownGuids: Set<String> = emptySet(),
    val consecutiveKnownToStop: Int = 5,
    val maxBytes: Long = 10L * 1024 * 1024,
    val preserveAscendingOrder: Boolean = false,
)

data class RssStreamSummary(
    val header: ParsedChannelHeader,
    val emittedEpisodes: Int,
    val stoppedEarly: Boolean,
    val detectedAscending: Boolean,
)
