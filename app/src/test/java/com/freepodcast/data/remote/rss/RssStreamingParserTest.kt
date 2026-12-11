package com.freepodcast.data.remote.rss

import com.freepodcast.core.network.BoundedInputStream
import com.freepodcast.core.network.StreamSizeLimitExceededException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

class RssStreamingParserTest {

    // --- BoundedInputStream tests ---

    @Test
    fun boundedInputStream_allowsExactLimitAndReturnsEof() {
        val payload = ByteArray(10) { (it + 1).toByte() }
        val bounded = BoundedInputStream(ByteArrayInputStream(payload), maxBytes = 10L)

        val readBuf = ByteArray(10)
        val count = bounded.read(readBuf, 0, readBuf.size)
        assertEquals(10, count)
        assertEquals(10L, bounded.bytesRead)
        assertEquals(-1, bounded.read())
        assertEquals(-1, bounded.read(ByteArray(4), 0, 4))
        assertEquals(10L, bounded.bytesRead)
    }

    @Test
    fun boundedInputStream_throwsWhenExceedingLimitViaSingleByteRead() {
        val payload = ByteArray(11) { it.toByte() }
        val bounded = BoundedInputStream(ByteArrayInputStream(payload), maxBytes = 10L)

        repeat(10) {
            assertTrue(bounded.read() >= 0)
        }
        assertEquals(10L, bounded.bytesRead)

        try {
            bounded.read()
            fail("Expected StreamSizeLimitExceededException on byte 11")
        } catch (e: StreamSizeLimitExceededException) {
            assertEquals(10L, e.maxBytes)
            assertEquals(11L, bounded.bytesRead)
        }
    }

    @Test
    fun boundedInputStream_throwsWhenExceedingLimitViaBulkRead() {
        val payload = ByteArray(11) { it.toByte() }
        val bounded = BoundedInputStream(ByteArrayInputStream(payload), maxBytes = 10L)
        val buf = ByteArray(32)

        try {
            bounded.read(buf, 0, buf.size)
            fail("Expected StreamSizeLimitExceededException on bulk read")
        } catch (e: StreamSizeLimitExceededException) {
            assertEquals(10L, e.maxBytes)
            assertEquals(11L, bounded.bytesRead)
        }
    }

    // --- truncateHtmlGracefully tests ---

    @Test
    fun truncateHtmlGracefully_leavesTextUnder30KbUnchanged() {
        val html = "<p>" + "a".repeat(29_000) + "</p>"
        val result = RssFeedParser.truncateHtmlGracefully(html, 30_720)
        assertEquals(html, result)
    }

    @Test
    fun truncateHtmlGracefully_cutsAtClosingParagraphOrBrInsidePreferredWindow() {
        val firstPara = "<p>First paragraph with enough content to pass sixty percent.</p>"
        val secondPara = "<p>Second paragraph that pushes the total well past the max char budget.</p>"
        val html = firstPara + secondPara
        val maxChars = 85 // 0.6 * 85 = 51; firstPara ends at 65 (inside [51, 84])

        val result = RssFeedParser.truncateHtmlGracefully(html, maxChars)
        assertEquals("$firstPara…", result)
        assertTrue(result.length <= maxChars)

        val brHtml = "Line one has several words here.<br/>Line two continues way beyond the limit."
        val brMax = 50 // 0.6 * 50 = 30; <br/> ends at 37 (inside [30, 49])
        val brResult = RssFeedParser.truncateHtmlGracefully(brHtml, brMax)
        assertEquals("Line one has several words here.<br/>…", brResult)
        assertTrue(brResult.length <= brMax)
    }

    @Test
    fun truncateHtmlGracefully_cutsAtWordBoundaryAndNeverSplitsAnchorTag() {
        val html = "<p>Check <a href=\"https://example.com/very/long/path/that/exceeds/limit\">this link</a></p>"
        val maxChars = 40 // lands in the middle of the <a href="..."> tag

        val result = RssFeedParser.truncateHtmlGracefully(html, maxChars)
        assertEquals("<p>Check…", result)
        assertFalse(result.contains("<a"))
        assertTrue(result.endsWith("…"))
        assertTrue(result.length <= maxChars)
    }

    @Test
    fun truncateHtmlGracefully_withoutBlockBoundaryCutsAtLastOutsideTagWhitespace() {
        val html = "Alpha beta gamma delta epsilon zeta eta theta"
        val result = RssFeedParser.truncateHtmlGracefully(html, 20)
        assertEquals("Alpha beta gamma…", result)
        assertTrue(result.length <= 20)
    }

    // --- parsePubDate tests ---

    @Test
    fun parsePubDate_parsesRfc1123NumericOffsetShortVariantsIsoAndReturnsZeroForGarbage() {
        val expectedJan15 = Instant.parse("2024-01-15T08:30:00Z").toEpochMilli()
        assertEquals(expectedJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 +0000"))
        assertEquals(expectedJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 10:30:00 +0200"))
        assertEquals(expectedJan15, RssFeedParser.parsePubDate("2024-01-15T08:30:00Z"))
        assertEquals(expectedJan15, RssFeedParser.parsePubDate("2024-01-15T10:30:00+02:00"))

        val expectedJan5 = Instant.parse("2024-01-05T08:30:00Z").toEpochMilli()
        assertEquals(expectedJan5, RssFeedParser.parsePubDate("Fri, 5 Jan 2024 08:30:00 GMT"))
        assertEquals(expectedJan5, RssFeedParser.parsePubDate("Fri, 5 Jan 2024 08:30 GMT"))
        assertEquals(expectedJan5, RssFeedParser.parsePubDate("5 Jan 2024 08:30:00 +0000"))

        assertEquals(0L, RssFeedParser.parsePubDate(""))
        assertEquals(0L, RssFeedParser.parsePubDate("   "))
        assertEquals(0L, RssFeedParser.parsePubDate("not-a-valid-date"))
        assertEquals(0L, RssFeedParser.parsePubDate("Mon, 30 Feb 2024 08:30:00 GMT"))
    }

    // --- Streaming parser tests ---

    @Test
    fun parseStreaming_2000EpisodeDescendingFeedStopsEarlyAtMaxEpisodes() {
        val xmlBytes = buildFeedXml(
            episodeCount = 2_000,
            ascending = false,
        ).toByteArray(StandardCharsets.UTF_8)
        val countingStream = CountingInputStream(ByteArrayInputStream(xmlBytes))

        val emittedBatches = mutableListOf<List<ParsedEpisode>>()
        var header: ParsedChannelHeader? = null

        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(countingStream),
            options = RssParseOptions(maxEpisodes = 15, batchSize = 64),
            onHeader = { header = it },
            onEpisodeBatch = { emittedBatches.add(it) },
        )

        assertNotNull(header)
        assertEquals("Test Podcast", header!!.title)
        assertTrue(summary.stoppedEarly)
        assertFalse(summary.detectedAscending)
        assertEquals(15, summary.emittedEpisodes)

        val allEpisodes = emittedBatches.flatten()
        assertEquals(15, allEpisodes.size)
        assertEquals("ep-2000", allEpisodes.first().guid)
        assertEquals("ep-1986", allEpisodes.last().guid)

        // Verify the underlying stream stopped well before reading the ~500 KB feed tail.
        assertTrue(
            "Expected early stop to avoid reading tail: read ${countingStream.bytesRead} of ${xmlBytes.size}",
            countingStream.bytesRead < xmlBytes.size / 4,
        )
    }

    @Test
    fun parseStreaming_250EpisodeDescendingFeedEmitsExpectedBatchSizes() {
        val xmlBytes = buildFeedXml(
            episodeCount = 250,
            ascending = false,
        ).toByteArray(StandardCharsets.UTF_8)

        val batchSizes = mutableListOf<Int>()
        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            options = RssParseOptions(maxEpisodes = 250, batchSize = 64),
            onEpisodeBatch = { batch -> batchSizes.add(batch.size) },
        )

        assertEquals(listOf(64, 64, 64, 58), batchSizes)
        assertEquals(250, summary.emittedEpisodes)
        assertFalse(summary.detectedAscending)
    }

    @Test
    fun parseStreaming_200EpisodeAscendingFeedDetectsAscendingAndReturns15NewestDescending() {
        val xmlBytes = buildFeedXml(
            episodeCount = 200,
            ascending = true,
        ).toByteArray(StandardCharsets.UTF_8)

        val emitted = mutableListOf<ParsedEpisode>()
        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            options = RssParseOptions(maxEpisodes = 15, batchSize = 64),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertTrue(summary.detectedAscending)
        assertFalse(summary.stoppedEarly)
        assertEquals(15, summary.emittedEpisodes)
        assertEquals(15, emitted.size)
        assertEquals((200 downTo 186).map { "ep-$it" }, emitted.map { it.guid })
    }

    @Test
    fun parseStreaming_pinnedOldTrailerThen2NewThen5KnownStopsEarlyEmittingOnly2New() {
        val items = buildList {
            // Index 0: pinned old trailer (already known)
            add(episodeXml("trailer", "Trailer", "2020-01-01T00:00:00Z"))
            // Index 1..2: 2 brand new episodes (descending)
            add(episodeXml("ep-10", "Episode 10", "2024-05-10T12:00:00Z"))
            add(episodeXml("ep-9", "Episode 9", "2024-05-09T12:00:00Z"))
            // Index 3..7: 5 already-known episodes
            for (i in 8 downTo 4) {
                add(episodeXml("ep-$i", "Episode $i", "2024-05-0${i}T12:00:00Z"))
            }
            // Tail episodes that should never be reached
            for (i in 3 downTo 1) {
                add(episodeXml("ep-$i", "Episode $i", "2024-05-0${i}T12:00:00Z"))
            }
        }
        val xmlBytes = wrapChannelXml(items).toByteArray(StandardCharsets.UTF_8)
        val knownGuids = setOf("trailer", "ep-8", "ep-7", "ep-6", "ep-5", "ep-4", "ep-3", "ep-2", "ep-1")

        val emitted = mutableListOf<ParsedEpisode>()
        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            options = RssParseOptions(
                maxEpisodes = 250,
                batchSize = 64,
                stopOnKnownGuids = knownGuids,
                consecutiveKnownToStop = 5,
            ),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertTrue(summary.stoppedEarly)
        assertFalse(summary.detectedAscending)
        assertEquals(2, summary.emittedEpisodes)
        assertEquals(listOf("ep-10", "ep-9"), emitted.map { it.guid })
    }

    @Test
    fun parseStreaming_zeroEpisodeFeedEmitsHeaderAndZeroEpisodes() {
        val xmlBytes = wrapChannelXml(emptyList()).toByteArray(StandardCharsets.UTF_8)
        var header: ParsedChannelHeader? = null
        val emitted = mutableListOf<ParsedEpisode>()

        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            onHeader = { header = it },
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertNotNull(header)
        assertEquals("Test Podcast", header!!.title)
        assertEquals(0, summary.emittedEpisodes)
        assertFalse(summary.stoppedEarly)
        assertFalse(summary.detectedAscending)
        assertTrue(emitted.isEmpty())
    }

    @Test
    fun parseStreaming_truncates50KbContentEncodedAndDropsDuplicateDescription() {
        val paragraph = "<p>Episode show notes paragraph with clean HTML boundaries and links.</p>"
        val largeHtml = buildString(52 * 1024) {
            while (length < 50 * 1024) {
                append(paragraph)
            }
        }
        val item = """
            <item>
              <guid>ep-large</guid>
              <title>Large Notes</title>
              <description>Short fallback description that should be cleared</description>
              <content:encoded><![CDATA[$largeHtml]]></content:encoded>
              <pubDate>Mon, 15 Jan 2024 08:30:00 +0000</pubDate>
              <enclosure url="https://example.com/large.mp3" type="audio/mpeg" length="12345" />
            </item>
        """.trimIndent()
        val xmlBytes = wrapChannelXml(listOf(item)).toByteArray(StandardCharsets.UTF_8)

        val emitted = mutableListOf<ParsedEpisode>()
        RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            options = RssParseOptions(maxDescriptionChars = 30_720),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertEquals(1, emitted.size)
        val html = emitted.single().descriptionHtml
        assertTrue("Expected truncated length <= 30720, was ${html.length}", html.length <= 30_720)
        assertTrue(html.endsWith("</p>…"))
        assertFalse(html.contains("Short fallback description"))
    }

    @Test
    fun parseStreaming_includeDescriptionFalseSkipsDescriptionAndContentEncoded() {
        val item = """
            <item>
              <guid>ep-nodesc</guid>
              <title>No Desc</title>
              <description><p>Should be skipped</p></description>
              <content:encoded><![CDATA[<p>Also skipped</p>]]></content:encoded>
              <pubDate>Mon, 15 Jan 2024 08:30:00 +0000</pubDate>
              <enclosure url="https://example.com/nodesc.mp3" type="audio/mpeg" length="100" />
            </item>
        """.trimIndent()
        val xmlBytes = wrapChannelXml(listOf(item)).toByteArray(StandardCharsets.UTF_8)

        val emitted = mutableListOf<ParsedEpisode>()
        RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xmlBytes)),
            options = RssParseOptions(includeDescription = false),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertEquals(1, emitted.size)
        assertEquals("", emitted.single().descriptionHtml)
    }

    // --- Test fixtures & StAX XmlPullParser adapter ---

    private fun buildFeedXml(episodeCount: Int, ascending: Boolean): String {
        val baseTime = Instant.parse("2024-01-01T00:00:00Z")
        val indices = if (ascending) (1..episodeCount) else (episodeCount downTo 1)
        val items = indices.map { idx ->
            val pubDate = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                ZonedDateTime.ofInstant(baseTime.plusSeconds(idx.toLong() * 3600L), ZoneOffset.UTC),
            )
            episodeXml("ep-$idx", "Episode $idx", pubDate)
        }
        return wrapChannelXml(items)
    }

    private fun episodeXml(guid: String, title: String, pubDate: String): String = """
        <item>
          <guid>$guid</guid>
          <title>$title</title>
          <description>Summary for $title</description>
          <pubDate>$pubDate</pubDate>
          <itunes:duration>1800</itunes:duration>
          <enclosure url="https://example.com/audio/$guid.mp3" type="audio/mpeg" length="1024" />
        </item>
    """.trimIndent()

    private fun wrapChannelXml(items: List<String>): String = buildString {
        append(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
                 xmlns:content="http://purl.org/rss/1.0/modules/content/"
                 xmlns:podcast="https://podcastindex.org/namespace/1.0">
              <channel>
                <title>Test Podcast</title>
                <itunes:author>Host Name</itunes:author>
                <description>Show description</description>
                <link>https://example.com</link>
                <itunes:image href="https://example.com/art.jpg" />
            """.trimIndent(),
        )
        append('\n')
        for (item in items) {
            append(item).append('\n')
        }
        append("  </channel>\n</rss>\n")
    }

    private class CountingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    private class StaxXmlPullParserAdapter(inputStream: InputStream) : XmlPullParser {
        private val reader: XMLStreamReader = XMLInputFactory.newInstance().apply {
            setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true)
        }.createXMLStreamReader(inputStream)

        private fun mapEvent(staxEvent: Int): Int = when (staxEvent) {
            XMLStreamConstants.START_DOCUMENT -> XmlPullParser.START_DOCUMENT
            XMLStreamConstants.END_DOCUMENT -> XmlPullParser.END_DOCUMENT
            XMLStreamConstants.START_ELEMENT -> XmlPullParser.START_TAG
            XMLStreamConstants.END_ELEMENT -> XmlPullParser.END_TAG
            XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE -> XmlPullParser.TEXT
            XMLStreamConstants.CDATA -> XmlPullParser.CDSECT
            XMLStreamConstants.COMMENT -> XmlPullParser.COMMENT
            else -> XmlPullParser.IGNORABLE_WHITESPACE
        }

        override fun getEventType(): Int = mapEvent(reader.eventType)

        override fun next(): Int {
            if (!reader.hasNext()) return XmlPullParser.END_DOCUMENT
            var event = reader.next()
            while (event == XMLStreamConstants.COMMENT ||
                event == XMLStreamConstants.PROCESSING_INSTRUCTION ||
                event == XMLStreamConstants.DTD
            ) {
                if (!reader.hasNext()) return XmlPullParser.END_DOCUMENT
                event = reader.next()
            }
            return mapEvent(event)
        }

        override fun nextTag(): Int {
            var type = next()
            while (type == XmlPullParser.TEXT && isWhitespace) {
                type = next()
            }
            if (type != XmlPullParser.START_TAG && type != XmlPullParser.END_TAG) {
                throw XmlPullParserException("Expected START_TAG or END_TAG, got $type")
            }
            return type
        }

        override fun require(type: Int, namespace: String?, name: String?) {
            if (type != eventType ||
                (namespace != null && namespace != getNamespace()) ||
                (name != null && name != getName())
            ) {
                throw XmlPullParserException("Expected ($type,$namespace,$name), got ($eventType,${getNamespace()},${getName()})")
            }
        }

        override fun getName(): String? = when (reader.eventType) {
            XMLStreamConstants.START_ELEMENT, XMLStreamConstants.END_ELEMENT -> reader.localName
            else -> null
        }

        override fun getNamespace(): String = when (reader.eventType) {
            XMLStreamConstants.START_ELEMENT, XMLStreamConstants.END_ELEMENT -> reader.namespaceURI.orEmpty()
            else -> ""
        }

        override fun getText(): String? = when (reader.eventType) {
            XMLStreamConstants.CHARACTERS,
            XMLStreamConstants.SPACE,
            XMLStreamConstants.CDATA,
            XMLStreamConstants.COMMENT -> reader.text
            else -> null
        }

        override fun isWhitespace(): Boolean = when (reader.eventType) {
            XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE -> reader.isWhiteSpace
            XMLStreamConstants.CDATA -> text.isNullOrBlank()
            else -> false
        }

        override fun getAttributeValue(namespace: String?, name: String?): String? {
            if (reader.eventType != XMLStreamConstants.START_ELEMENT || name == null) return null
            return reader.getAttributeValue(namespace, name)
        }

        override fun setFeature(name: String?, state: Boolean) = Unit
        override fun getFeature(name: String?): Boolean = name == XmlPullParser.FEATURE_PROCESS_NAMESPACES
        override fun setProperty(name: String?, value: Any?) = Unit
        override fun getProperty(name: String?): Any? = null
        override fun setInput(inReader: Reader?) = throw UnsupportedOperationException()
        override fun setInput(inputStream: InputStream?, inputEncoding: String?) = throw UnsupportedOperationException()
        override fun getInputEncoding(): String? = reader.characterEncodingScheme
        override fun defineEntityReplacementText(entityName: String?, replacementText: String?) = Unit
        override fun getNamespaceCount(depth: Int): Int = reader.namespaceCount
        override fun getNamespacePrefix(pos: Int): String? = reader.getNamespacePrefix(pos)
        override fun getNamespaceUri(pos: Int): String? = reader.getNamespaceURI(pos)
        override fun getNamespace(prefix: String?): String? = reader.getNamespaceURI(prefix)
        override fun getDepth(): Int = 0
        override fun getPositionDescription(): String = "line ${reader.location?.lineNumber}"
        override fun getLineNumber(): Int = reader.location?.lineNumber ?: -1
        override fun getColumnNumber(): Int = reader.location?.columnNumber ?: -1
        override fun getTextCharacters(holderForStartAndLength: IntArray?): CharArray = text.orEmpty().toCharArray()
        override fun getPrefix(): String? = reader.prefix
        override fun isEmptyElementTag(): Boolean = false
        override fun getAttributeCount(): Int = reader.attributeCount
        override fun getAttributeNamespace(index: Int): String = reader.getAttributeNamespace(index).orEmpty()
        override fun getAttributeName(index: Int): String = reader.getAttributeLocalName(index)
        override fun getAttributePrefix(index: Int): String? = reader.getAttributePrefix(index)
        override fun getAttributeType(index: Int): String = reader.getAttributeType(index) ?: "CDATA"
        override fun isAttributeDefault(index: Int): Boolean = false
        override fun getAttributeValue(index: Int): String = reader.getAttributeValue(index)
        override fun nextToken(): Int = next()
        override fun nextText(): String = throw UnsupportedOperationException()
    }
}
