package com.freepodcast.data.remote.rss

import android.util.Xml
import com.freepodcast.core.network.BoundedInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.text.ParsePosition
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Streaming, zero-DOM RSS 2.0 / iTunes Podcast parser backed by Android's native [XmlPullParser].
 * Consumes bytes incrementally from [InputStream] to keep RAM and GC pressure minimal even on
 * feeds with thousands of episodes.
 */
object RssFeedParser {

    private const val NS_ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
    private const val NS_CONTENT = "http://purl.org/rss/1.0/modules/content/"
    private const val NS_PODCAST = "https://podcastindex.org/namespace/1.0"

    private val fallbackDateFormatters = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm Z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH),
        DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss z", Locale.ENGLISH),
        DateTimeFormatter.ISO_ZONED_DATE_TIME,
    )

    private const val STREAM_BUFFER_BYTES = 32 * 1024
    private const val TRUNCATION_LOOKAHEAD_CHARS = 512
    private const val MAX_META_FIELD_CHARS = 2_048

    private enum class StreamOrderState {
        DIRECT,
        DETECTING,
        DESCENDING,
        ASCENDING,
    }

    @Throws(XmlPullParserException::class, IOException::class)
    fun parse(
        inputStream: InputStream,
        options: RssParseOptions = RssParseOptions(),
    ): ParsedFeed {
        val initialCapacity = if (options.maxEpisodes == Int.MAX_VALUE) {
            32
        } else {
            options.maxEpisodes.coerceIn(0, 64)
        }
        val episodes = ArrayList<ParsedEpisode>(initialCapacity)
        val summary = parseStreaming(
            inputStream = inputStream,
            options = options,
            onEpisodeBatch = { batch -> episodes.addAll(batch) },
        )
        return ParsedFeed(
            title = summary.header.title,
            author = summary.header.author,
            description = summary.header.description,
            websiteUrl = summary.header.websiteUrl,
            artworkUrl = summary.header.artworkUrl,
            episodes = episodes,
        )
    }

    @Throws(XmlPullParserException::class, IOException::class)
    fun parseStreaming(
        inputStream: InputStream,
        options: RssParseOptions = RssParseOptions(),
        onHeader: (ParsedChannelHeader) -> Unit = {},
        onEpisodeBatch: (List<ParsedEpisode>) -> Unit,
    ): RssStreamSummary {
        val bounded = BoundedInputStream(inputStream, options.maxBytes)
        val buffered = BufferedInputStream(bounded, STREAM_BUFFER_BYTES)
        val parser = createPullParser(buffered)
        return parseStreamingWithParser(
            parser = parser,
            options = options,
            onHeader = onHeader,
            onEpisodeBatch = onEpisodeBatch,
        )
    }

    @Throws(XmlPullParserException::class, IOException::class)
    internal fun parseStreamingWithParser(
        parser: XmlPullParser,
        options: RssParseOptions = RssParseOptions(),
        onHeader: (ParsedChannelHeader) -> Unit = {},
        onEpisodeBatch: (List<ParsedEpisode>) -> Unit,
    ): RssStreamSummary {
        if (parser.eventType == XmlPullParser.START_DOCUMENT) {
            parser.nextTag()
        }
        return readRssStreaming(parser, options, onHeader, onEpisodeBatch)
    }

    private fun createPullParser(inputStream: InputStream): XmlPullParser {
        val parser = try {
            Xml.newPullParser()
        } catch (_: RuntimeException) {
            null
        } ?: XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        parser.setInput(inputStream, null)
        return parser
    }

    private fun readRssStreaming(
        parser: XmlPullParser,
        options: RssParseOptions,
        onHeader: (ParsedChannelHeader) -> Unit,
        onEpisodeBatch: (List<ParsedEpisode>) -> Unit,
    ): RssStreamSummary {
        parser.require(XmlPullParser.START_TAG, null, "rss")
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "channel") {
                return readChannelStreaming(parser, options, onHeader, onEpisodeBatch)
            } else {
                skip(parser)
            }
        }
        throw XmlPullParserException("Missing <channel> tag in RSS feed")
    }

    private fun readChannelStreaming(
        parser: XmlPullParser,
        options: RssParseOptions,
        onHeader: (ParsedChannelHeader) -> Unit,
        onEpisodeBatch: (List<ParsedEpisode>) -> Unit,
    ): RssStreamSummary {
        parser.require(XmlPullParser.START_TAG, null, "channel")

        val batchSize = options.batchSize.coerceAtLeast(1)
        val maxEpisodes = options.maxEpisodes.coerceAtLeast(0)
        val hasKnownFilter = options.stopOnKnownGuids.isNotEmpty() && options.consecutiveKnownToStop > 0
        val scratchSb = StringBuilder(512)

        var title = ""
        var author = ""
        var description = ""
        var websiteUrl: String? = null
        var artworkUrl: String? = null
        var headerEmitted = false
        var header: ParsedChannelHeader? = null

        var state = if (options.preserveAscendingOrder || maxEpisodes == Int.MAX_VALUE) {
            StreamOrderState.DIRECT
        } else {
            StreamOrderState.DETECTING
        }

        val batch = ArrayList<ParsedEpisode>(minOf(batchSize, 64))
        val probeBuffer = ArrayList<ParsedEpisode>(4)
        val positiveDates = LongArray(3)
        var positiveDateCount = 0
        var slidingWindow: ArrayDeque<ParsedEpisode>? = null

        var emittedCount = 0
        var consecutiveKnown = 0
        var stoppedEarly = false
        var detectedAscending = false

        fun ensureHeaderEmitted() {
            if (!headerEmitted) {
                val resolved = ParsedChannelHeader(
                    title = title.trim(),
                    author = author.trim(),
                    description = description.trim(),
                    websiteUrl = websiteUrl?.trim(),
                    artworkUrl = artworkUrl?.trim(),
                )
                header = resolved
                headerEmitted = true
                onHeader(resolved)
            }
        }

        fun flushBatch() {
            if (batch.isNotEmpty()) {
                onEpisodeBatch(batch.toList())
                batch.clear()
            }
        }

        fun acceptStreamingEpisode(ep: ParsedEpisode, checkKnown: Boolean): Boolean {
            if (maxEpisodes == 0) {
                stoppedEarly = true
                return true
            }
            if (checkKnown && hasKnownFilter) {
                if (ep.guid in options.stopOnKnownGuids) {
                    consecutiveKnown++
                    if (consecutiveKnown >= options.consecutiveKnownToStop) {
                        stoppedEarly = true
                        return true
                    }
                    return false
                } else {
                    consecutiveKnown = 0
                }
            }
            batch.add(ep)
            emittedCount++
            if (batch.size >= batchSize) {
                flushBatch()
            }
            if (emittedCount >= maxEpisodes) {
                stoppedEarly = true
                return true
            }
            return false
        }

        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            val ns = parser.namespace
            when (parser.name) {
                "title" -> if (ns.isEmpty()) title = readText(parser, scratchSb, MAX_META_FIELD_CHARS) else skip(parser)
                "description" -> {
                    if (ns.isEmpty()) {
                        description = readText(parser, scratchSb, options.maxDescriptionChars)
                    } else {
                        skip(parser)
                    }
                }
                "link" -> {
                    if (ns.isEmpty()) {
                        websiteUrl = readText(parser, scratchSb, MAX_META_FIELD_CHARS).ifBlank { null }
                    } else {
                        skip(parser)
                    }
                }
                "author" -> if (ns == NS_ITUNES) author = readText(parser, scratchSb, MAX_META_FIELD_CHARS) else skip(parser)
                "image" -> {
                    when (ns) {
                        NS_ITUNES -> {
                            val href = parser.getAttributeValue(null, "href")
                            if (!href.isNullOrBlank()) artworkUrl = href
                            skip(parser)
                        }
                        "" -> {
                            val nestedUrl = readRssImageUrl(parser, scratchSb)
                            if (artworkUrl == null && !nestedUrl.isNullOrBlank()) {
                                artworkUrl = nestedUrl
                            }
                        }
                        else -> skip(parser)
                    }
                }
                "item" -> {
                    ensureHeaderEmitted()
                    if (maxEpisodes == 0) {
                        stoppedEarly = true
                        break
                    }
                    val episode = readItem(parser, scratchSb, options) ?: continue
                    when (state) {
                        StreamOrderState.DIRECT -> {
                            val checkKnown = !options.preserveAscendingOrder
                            if (acceptStreamingEpisode(episode, checkKnown)) break
                        }
                        StreamOrderState.DESCENDING -> {
                            if (acceptStreamingEpisode(episode, checkKnown = true)) break
                        }
                        StreamOrderState.ASCENDING -> {
                            val window = slidingWindow!!
                            if (window.size >= maxEpisodes) {
                                window.removeFirst()
                            }
                            window.addLast(episode)
                        }
                        StreamOrderState.DETECTING -> {
                            probeBuffer.add(episode)
                            if (episode.publishedAt > 0L && positiveDateCount < 3) {
                                positiveDates[positiveDateCount++] = episode.publishedAt
                            }
                            if (positiveDateCount >= 3 || probeBuffer.size >= batchSize) {
                                if (isProbeAscending(positiveDates, positiveDateCount)) {
                                    state = StreamOrderState.ASCENDING
                                    detectedAscending = true
                                    val window = ArrayDeque<ParsedEpisode>(minOf(maxEpisodes + 1, 1024))
                                    for (buffered in probeBuffer) {
                                        if (window.size >= maxEpisodes) {
                                            window.removeFirst()
                                        }
                                        window.addLast(buffered)
                                    }
                                    probeBuffer.clear()
                                    slidingWindow = window
                                } else {
                                    state = StreamOrderState.DESCENDING
                                    var shouldBreak = false
                                    for (buffered in probeBuffer) {
                                        if (acceptStreamingEpisode(buffered, checkKnown = true)) {
                                            shouldBreak = true
                                            break
                                        }
                                    }
                                    probeBuffer.clear()
                                    if (shouldBreak) break
                                }
                            }
                        }
                    }
                }
                else -> skip(parser)
            }
        }

        ensureHeaderEmitted()

        if (!stoppedEarly && state == StreamOrderState.DETECTING && probeBuffer.isNotEmpty()) {
            if (isProbeAscending(positiveDates, positiveDateCount)) {
                detectedAscending = true
                val start = (probeBuffer.size - maxEpisodes).coerceAtLeast(0)
                for (i in probeBuffer.size - 1 downTo start) {
                    batch.add(probeBuffer[i])
                    emittedCount++
                    if (batch.size >= batchSize) {
                        flushBatch()
                    }
                }
            } else {
                for (buffered in probeBuffer) {
                    if (acceptStreamingEpisode(buffered, checkKnown = true)) break
                }
            }
            probeBuffer.clear()
        }

        slidingWindow?.let { window ->
            while (window.isNotEmpty()) {
                batch.add(window.removeLast())
                emittedCount++
                if (batch.size >= batchSize) {
                    flushBatch()
                }
            }
        }

        flushBatch()

        return RssStreamSummary(
            header = header!!,
            emittedEpisodes = emittedCount,
            stoppedEarly = stoppedEarly,
            detectedAscending = detectedAscending,
        )
    }

    private fun isProbeAscending(positiveDates: LongArray, count: Int): Boolean {
        return when {
            count >= 3 -> {
                positiveDates[0] <= positiveDates[1] &&
                    positiveDates[1] <= positiveDates[2] &&
                    positiveDates[0] < positiveDates[2]
            }
            count == 2 -> positiveDates[0] < positiveDates[1]
            else -> false
        }
    }

    private fun readRssImageUrl(parser: XmlPullParser, scratchSb: StringBuilder): String? {
        parser.require(XmlPullParser.START_TAG, "", "image")
        var url: String? = null
        while (parser.next() != XmlPullParser.END_TAG) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            if (parser.name == "url") {
                url = readText(parser, scratchSb, MAX_META_FIELD_CHARS)
            } else {
                skip(parser)
            }
        }
        return url
    }

    private fun readItem(
        parser: XmlPullParser,
        scratchSb: StringBuilder,
        options: RssParseOptions,
    ): ParsedEpisode? {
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
                "title" -> if (ns.isEmpty()) title = readText(parser, scratchSb, MAX_META_FIELD_CHARS) else skip(parser)
                "guid" -> if (ns.isEmpty()) guid = readText(parser, scratchSb, MAX_META_FIELD_CHARS) else skip(parser)
                "description" -> {
                    if (ns.isEmpty() && options.includeDescription && contentEncoded.isNullOrBlank()) {
                        description = readText(parser, scratchSb, options.maxDescriptionChars)
                    } else {
                        skip(parser)
                    }
                }
                "encoded" -> {
                    if (ns == NS_CONTENT && options.includeDescription) {
                        val text = readText(parser, scratchSb, options.maxDescriptionChars)
                        if (text.isNotBlank()) {
                            contentEncoded = text
                            description = ""
                        }
                    } else {
                        skip(parser)
                    }
                }
                "pubDate" -> {
                    if (ns.isEmpty()) {
                        publishedAt = parsePubDate(readText(parser, scratchSb, MAX_META_FIELD_CHARS))
                    } else {
                        skip(parser)
                    }
                }
                "duration" -> {
                    if (ns == NS_ITUNES) {
                        durationMs = parseDurationMs(readText(parser, scratchSb, MAX_META_FIELD_CHARS))
                    } else {
                        skip(parser)
                    }
                }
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
        val resolvedDescription = if (options.includeDescription) {
            (contentEncoded ?: description).trim()
        } else {
            ""
        }

        return ParsedEpisode(
            guid = resolvedGuid,
            title = title.trim(),
            descriptionHtml = resolvedDescription,
            audioUrl = resolvedAudioUrl,
            mimeType = mimeType,
            durationMs = durationMs,
            publishedAt = publishedAt,
            artworkUrl = artworkUrl,
            chaptersUrl = chaptersUrl,
        )
    }

    private fun readText(
        parser: XmlPullParser,
        scratchSb: StringBuilder,
        maxChars: Int = 0,
    ): String {
        scratchSb.setLength(0)
        val captureCap = if (maxChars > 0) {
            if (maxChars > Int.MAX_VALUE - TRUNCATION_LOOKAHEAD_CHARS) {
                Int.MAX_VALUE
            } else {
                maxChars + TRUNCATION_LOOKAHEAD_CHARS
            }
        } else {
            Int.MAX_VALUE
        }

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    if (scratchSb.length < captureCap) {
                        val text = parser.text
                        if (!text.isNullOrEmpty()) {
                            val remaining = captureCap - scratchSb.length
                            if (text.length <= remaining) {
                                scratchSb.append(text)
                            } else {
                                scratchSb.append(text, 0, remaining)
                            }
                        }
                    }
                }
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
            }
        }

        return if (maxChars > 0 && scratchSb.length > maxChars) {
            truncateHtmlGracefully(scratchSb, maxChars)
        } else {
            scratchSb.toString()
        }
    }

    internal fun truncateHtmlGracefully(raw: CharSequence, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (raw.length <= maxChars) return raw.toString()
        if (maxChars == 1) return "…"

        val contentBudget = maxChars - 1
        val minBlockBoundary = (maxChars * 0.6).toInt()

        var inTag = false
        var tagStart = -1
        var quoteChar = '\u0000'
        var lastBlockBoundary = -1
        var lastSafeWhitespace = -1

        var i = 0
        while (i < contentBudget) {
            val ch = raw[i]
            if (!inTag) {
                if (ch == '<' && isLikelyTagStart(raw, i)) {
                    inTag = true
                    tagStart = i
                    quoteChar = '\u0000'
                } else if (ch.isWhitespace()) {
                    lastSafeWhitespace = i
                }
            } else {
                if (quoteChar != '\u0000') {
                    if (ch == quoteChar) {
                        quoteChar = '\u0000'
                    }
                } else if (ch == '"' || ch == '\'') {
                    quoteChar = ch
                } else if (ch == '>') {
                    val tagEnd = i + 1
                    inTag = false
                    if (tagEnd in minBlockBoundary..contentBudget &&
                        isBlockBoundaryTag(raw, tagStart, tagEnd)
                    ) {
                        lastBlockBoundary = tagEnd
                    }
                }
            }
            i++
        }

        var cutPos = when {
            lastBlockBoundary != -1 -> lastBlockBoundary
            lastSafeWhitespace != -1 -> lastSafeWhitespace
            inTag -> tagStart.coerceAtLeast(0)
            else -> contentBudget
        }

        // Trim any trailing whitespace before appending the ellipsis.
        while (cutPos > 0 && raw[cutPos - 1].isWhitespace()) {
            cutPos--
        }

        return buildString(cutPos + 1) {
            append(raw, 0, cutPos)
            append('…')
        }
    }

    private fun isLikelyTagStart(raw: CharSequence, index: Int): Boolean {
        val nextIndex = index + 1
        if (nextIndex >= raw.length) return false
        val next = raw[nextIndex]
        return next.isLetter() || next == '/' || next == '!' || next == '?'
    }

    private fun isBlockBoundaryTag(raw: CharSequence, start: Int, end: Int): Boolean {
        if (end - start < 4) return false
        var lo = start + 1
        var hi = end - 1
        while (lo < hi && raw[lo].isWhitespace()) lo++
        while (hi > lo && raw[hi - 1].isWhitespace()) hi--
        if (lo >= hi) return false

        return if (raw[lo] == '/') {
            lo++
            while (lo < hi && raw[lo].isWhitespace()) lo++
            val len = hi - lo
            (len == 1 && raw[lo].equals('p', ignoreCase = true)) ||
                (len == 2 && raw[lo].equals('l', ignoreCase = true) && raw[lo + 1].equals('i', ignoreCase = true)) ||
                (len == 3 &&
                    raw[lo].equals('d', ignoreCase = true) &&
                    raw[lo + 1].equals('i', ignoreCase = true) &&
                    raw[lo + 2].equals('v', ignoreCase = true))
        } else {
            if (hi - lo >= 2 &&
                raw[lo].equals('b', ignoreCase = true) &&
                raw[lo + 1].equals('r', ignoreCase = true)
            ) {
                val rest = lo + 2
                if (rest == hi || (raw[rest] == '/' && rest + 1 == hi)) {
                    true
                } else if (raw[rest].isWhitespace()) {
                    var k = rest + 1
                    while (k < hi && raw[k].isWhitespace()) k++
                    k == hi || (raw[k] == '/' && k + 1 == hi)
                } else {
                    false
                }
            } else {
                false
            }
        }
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
        val pos = ParsePosition(0)
        for (formatter in fallbackDateFormatters) {
            pos.index = 0
            pos.errorIndex = -1
            val unresolved = formatter.parseUnresolved(trimmed, pos)
            if (unresolved != null && pos.errorIndex == -1 && pos.index == trimmed.length) {
                try {
                    return formatter.parse(trimmed, ZonedDateTime::from).toInstant().toEpochMilli()
                } catch (_: DateTimeException) {
                    // Calendar field resolution failed (e.g., Feb 30); try next pattern.
                }
            }
        }
        return 0L
    }
}
