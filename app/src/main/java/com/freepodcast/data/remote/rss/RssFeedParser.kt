package com.freepodcast.data.remote.rss

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Streaming, zero-DOM RSS 2.0 / iTunes Podcast parser backed by Android's native [XmlPullParser].
 * Consumes bytes incrementally from [InputStream] to keep RAM and GC pressure minimal even on
 * feeds with hundreds of episodes.
 */
object RssFeedParser {

    private const val NS_ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
    private const val NS_CONTENT = "http://purl.org/rss/1.0/modules/content/"
    private const val NS_PODCAST = "https://podcastindex.org/namespace/1.0"

    private val fallbackDateFormatters = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
        DateTimeFormatter.ISO_ZONED_DATE_TIME,
    )

    private const val STREAM_BUFFER_BYTES = 32 * 1024

    @Throws(XmlPullParserException::class, IOException::class)
    fun parse(inputStream: InputStream): ParsedFeed {
        val buffered = inputStream as? BufferedInputStream
            ?: BufferedInputStream(inputStream, STREAM_BUFFER_BYTES)
        val parser = Xml.newPullParser().apply {
            setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(buffered, null)
        }
        parser.nextTag()
        return readRss(parser)
    }

    private fun readRss(parser: XmlPullParser): ParsedFeed {
        parser.require(XmlPullParser.START_TAG, null, "rss")
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "channel") {
                return readChannel(parser)
            } else {
                skip(parser)
            }
        }
        throw XmlPullParserException("Missing <channel> tag in RSS feed")
    }

    private fun readChannel(parser: XmlPullParser): ParsedFeed {
        parser.require(XmlPullParser.START_TAG, null, "channel")

        var title = ""
        var author = ""
        var description = ""
        var websiteUrl: String? = null
        var artworkUrl: String? = null
        val episodes = ArrayList<ParsedEpisode>(32)

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            val ns = parser.namespace
            when (parser.name) {
                "title" -> if (ns.isEmpty()) title = readText(parser) else skip(parser)
                "description" -> if (ns.isEmpty()) description = readText(parser) else skip(parser)
                "link" -> if (ns.isEmpty()) websiteUrl = readText(parser).ifBlank { null } else skip(parser)
                "author" -> if (ns == NS_ITUNES) author = readText(parser) else skip(parser)
                "image" -> {
                    when (ns) {
                        NS_ITUNES -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) artworkUrl = href
                            skip(parser)
                        }
                        "" -> {
                            val nestedUrl = readRssImageUrl(parser)
                            if (artworkUrl == null && !nestedUrl.isNullOrBlank()) {
                                artworkUrl = nestedUrl
                            }
                        }
                        else -> skip(parser)
                    }
                }
                "item" -> {
                    readItem(parser)?.let { episodes.add(it) }
                }
                else -> skip(parser)
            }
        }

        return ParsedFeed(
            title = title.trim(),
            author = author.trim(),
            description = description.trim(),
            websiteUrl = websiteUrl?.trim(),
            artworkUrl = artworkUrl?.trim(),
            episodes = episodes,
        )
    }

    private fun readRssImageUrl(parser: XmlPullParser): String? {
        parser.require(XmlPullParser.START_TAG, "", "image")
        var url: String? = null
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "url") {
                url = readText(parser)
            } else {
                skip(parser)
            }
        }
        return url
    }

    private fun readItem(parser: XmlPullParser): ParsedEpisode? {
        parser.require(XmlPullParser.START_TAG, null, "item")

        var guid: String? = null
        var title = ""
        var description = ""
        var contentEncoded: String? = null
        var audioUrl: String? = null
        var mimeType = "audio/mpeg"
        var durationMs = 0L
        var publishedAt = 0L
        var artworkUrl: String? = null
        var chaptersUrl: String? = null

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            val ns = parser.namespace
            when (parser.name) {
                "title" -> if (ns.isEmpty()) title = readText(parser) else skip(parser)
                "guid" -> if (ns.isEmpty()) guid = readText(parser) else skip(parser)
                "description" -> if (ns.isEmpty()) description = readText(parser) else skip(parser)
                "encoded" -> if (ns == NS_CONTENT) contentEncoded = readText(parser) else skip(parser)
                "pubDate" -> if (ns.isEmpty()) publishedAt = parsePubDate(readText(parser)) else skip(parser)
                "duration" -> if (ns == NS_ITUNES) durationMs = parseDurationMs(readText(parser)) else skip(parser)
                "image" -> {
                    if (ns == NS_ITUNES) {
                        artworkUrl = parser.getAttributeValue(null, "href")?.ifBlank { null }
                    }
                    skip(parser)
                }
                "enclosure" -> {
                    if (ns.isEmpty()) {
                        val url = parser.getAttributeValue(null, "url")
                        val type = parser.getAttributeValue(null, "type")
                        if (!url.isNullOrBlank()) {
                            audioUrl = url.trim()
                            if (!type.isNullOrBlank()) mimeType = type.trim()
                        }
                    }
                    skip(parser)
                }
                "chapters" -> {
                    if (ns == NS_PODCAST) {
                        val url = parser.getAttributeValue(null, "url")?.trim()
                        val type = parser.getAttributeValue(null, "type")
                        if (url != null &&
                            (url.startsWith("http://") || url.startsWith("https://")) &&
                            (type.isNullOrBlank() || type.contains("json", ignoreCase = true))
                        ) {
                            chaptersUrl = url
                        }
                    }
                    skip(parser)
                }
                else -> skip(parser)
            }
        }

        val resolvedAudioUrl = audioUrl ?: return null
        val resolvedGuid = guid?.takeIf { it.isNotBlank() } ?: resolvedAudioUrl

        return ParsedEpisode(
            guid = resolvedGuid,
            title = title.trim(),
            descriptionHtml = (contentEncoded ?: description).trim(),
            audioUrl = resolvedAudioUrl,
            mimeType = mimeType,
            durationMs = durationMs,
            publishedAt = publishedAt,
            artworkUrl = artworkUrl,
            chaptersUrl = chaptersUrl,
        )
    }

    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text ?: "")
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
            }
        }
        return sb.toString()
    }

    private fun skip(parser: XmlPullParser) {
        if (parser.eventType != XmlPullParser.START_TAG) {
            throw IllegalStateException("Expected START_TAG before skip()")
        }
        var depth = 1
        while (depth != 0) {
            when (parser.next()) {
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.START_TAG -> depth++
            }
        }
    }

    internal fun parseDurationMs(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0L
        val parts = trimmed.split(":")
        return try {
            val totalSeconds = when (parts.size) {
                1 -> parts[0].toLong()
                2 -> parts[0].toLong() * 60L + parts[1].toLong()
                3 -> parts[0].toLong() * 3_600L + parts[1].toLong() * 60L + parts[2].toLong()
                else -> 0L
            }
            totalSeconds.coerceAtLeast(0L) * 1_000L
        } catch (_: NumberFormatException) {
            0L
        }
    }

    internal fun parsePubDate(raw: String): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return 0L
        for (formatter in fallbackDateFormatters) {
            try {
                return ZonedDateTime.parse(trimmed, formatter).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try next pattern
            }
        }
        return try {
            Instant.parse(trimmed).toEpochMilli()
        } catch (_: DateTimeParseException) {
            0L
        }
    }
}
