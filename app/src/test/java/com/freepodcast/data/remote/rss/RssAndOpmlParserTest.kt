package com.freepodcast.data.remote.rss

import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.Reader
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

class RssAndOpmlParserTest {

    @Test
    fun parseDurationMs_parsesSecondsMinutesHoursAndRejectsInvalidOrNegative() {
        assertEquals(3_600_000L, RssFeedParser.parseDurationMs("3600"))
        assertEquals(2_730_000L, RssFeedParser.parseDurationMs("45:30"))
        assertEquals(3_725_000L, RssFeedParser.parseDurationMs("1:02:05"))
        assertEquals(90_000L, RssFeedParser.parseDurationMs("  90  "))
        assertEquals(0L, RssFeedParser.parseDurationMs(""))
        assertEquals(0L, RssFeedParser.parseDurationMs("   "))
        assertEquals(0L, RssFeedParser.parseDurationMs("invalid"))
        assertEquals(0L, RssFeedParser.parseDurationMs("1:02:03:04"))
        assertEquals(0L, RssFeedParser.parseDurationMs("-120"))
        assertEquals(0L, RssFeedParser.parseDurationMs("-1:30"))
    }

    @Test
    fun parsePubDate_parsesRfc1123ShortVariantsAndIsoZonedDates() {
        val expectedJan15 = Instant.parse("2024-01-15T08:30:00Z").toEpochMilli()
        assertEquals(
            expectedJan15,
            RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 +0000"),
        )
        assertEquals(
            expectedJan15,
            RssFeedParser.parsePubDate("2024-01-15T10:30:00+02:00"),
        )
        assertEquals(
            expectedJan15,
            RssFeedParser.parsePubDate("2024-01-15T08:30:00Z"),
        )

        val expectedJan5 = Instant.parse("2024-01-05T08:30:00Z").toEpochMilli()
        assertEquals(
            expectedJan5,
            RssFeedParser.parsePubDate("Fri, 5 Jan 2024 08:30:00 GMT"),
        )
        assertEquals(
            expectedJan5,
            RssFeedParser.parsePubDate("Fri, 5 Jan 2024 08:30 GMT"),
        )
        assertEquals(
            expectedJan5,
            RssFeedParser.parsePubDate("5 Jan 2024 08:30:00 +0000"),
        )
    }

    @Test
    fun parsePubDate_returnsZeroForEmptyOrInvalidDates() {
        assertEquals(0L, RssFeedParser.parsePubDate(""))
        assertEquals(0L, RssFeedParser.parsePubDate("   "))
        assertEquals(0L, RssFeedParser.parsePubDate("not-a-valid-date"))
    }

    @Test
    fun opmlExport_writesValidXmlEscapingSpecialCharsAndExcludingRadioStations() {
        val specialTitle = """Tech & "Audio" <Show> 'Live'"""
        val podcastUrl = "https://example.com/feed.xml?a=1&b=2"
        val podcastSite = "https://example.com/?q=<home>"

        val subscriptions = listOf(
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = specialTitle,
                feedUrl = podcastUrl,
                websiteUrl = podcastSite,
            ),
            SubscriptionEntity(
                sourceType = SourceType.RADIO,
                title = "SomaFM Groove Salad",
                feedUrl = "https://somafm.com/groovesalad",
                streamUrl = "https://ice1.somafm.com/groovesalad-128-mp3",
            ),
        )

        val xml = OpmlParser.export(subscriptions)

        assertTrue(xml.contains("<opml version=\"2.0\">"))
        assertTrue(xml.contains("<title>FreePodcast Subscriptions</title>"))
        assertFalse(xml.contains("SomaFM Groove Salad"))

        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        val outlines = doc.getElementsByTagName("outline")
        assertEquals(1, outlines.length)

        val outline = outlines.item(0) as Element
        assertEquals("rss", outline.getAttribute("type"))
        assertEquals(specialTitle, outline.getAttribute("text"))
        assertEquals(specialTitle, outline.getAttribute("title"))
        assertEquals(podcastUrl, outline.getAttribute("xmlUrl"))
        assertEquals(podcastSite, outline.getAttribute("htmlUrl"))
    }

    @Test
    fun opmlExport_excludesPrivatePodcastsAndAudiobooksWhenIncludePrivateIsFalse() {
        val subscriptions = listOf(
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "Public Show",
                feedUrl = "https://example.com/public.xml",
                isPrivate = false,
            ),
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "Secret Member Feed",
                feedUrl = "https://user:token@example.com/private.xml",
                isPrivate = true,
            ),
            SubscriptionEntity(
                sourceType = SourceType.AUDIOBOOK,
                title = "Moby Dick",
                feedUrl = "https://archive.org/details/moby_dick",
                isPrivate = false,
            ),
            SubscriptionEntity(
                sourceType = SourceType.RADIO,
                title = "Chill Radio",
                feedUrl = "https://radio.example.com/chill",
                streamUrl = "https://radio.example.com/chill.mp3",
            ),
        )

        val xml = OpmlParser.export(subscriptions, includePrivate = false)

        assertTrue(xml.contains("Public Show"))
        assertFalse(xml.contains("Secret Member Feed"))
        assertFalse(xml.contains("private.xml"))
        assertFalse(xml.contains("Moby Dick"))
        assertFalse(xml.contains("Chill Radio"))

        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        val outlines = doc.getElementsByTagName("outline")
        assertEquals(1, outlines.length)
        assertEquals("Public Show", (outlines.item(0) as Element).getAttribute("title"))
    }

    @Test
    fun opmlExport_includePrivateIncludesPrivatePodcastsWhileExcludingRadiosAndAudiobooks() {
        val subscriptions = listOf(
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "Public Show",
                feedUrl = "https://example.com/public.xml",
                isPrivate = false,
            ),
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "Secret Member Feed",
                feedUrl = "https://user:token@example.com/private.xml",
                isPrivate = true,
            ),
            SubscriptionEntity(
                sourceType = SourceType.AUDIOBOOK,
                title = "Moby Dick",
                feedUrl = "https://archive.org/details/moby_dick",
                isPrivate = true,
            ),
            SubscriptionEntity(
                sourceType = SourceType.RADIO,
                title = "Chill Radio",
                feedUrl = "https://radio.example.com/chill",
                streamUrl = "https://radio.example.com/chill.mp3",
            ),
        )

        val xml = OpmlParser.export(subscriptions, includePrivate = true)

        assertTrue(xml.contains("Public Show"))
        assertTrue(xml.contains("Secret Member Feed"))
        assertFalse(xml.contains("Moby Dick"))
        assertFalse(xml.contains("Chill Radio"))

        val doc = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))
        val outlines = doc.getElementsByTagName("outline")
        assertEquals(2, outlines.length)
        assertEquals("Public Show", (outlines.item(0) as Element).getAttribute("title"))
        assertEquals("Secret Member Feed", (outlines.item(1) as Element).getAttribute("title"))
    }

    @Test
    fun opmlParse_enforcesMaxOpmlEntriesCap() {
        val opml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append("<opml version=\"2.0\"><body>")
            for (i in 1..550) {
                append("""<outline type="rss" text="Show $i" title="Show $i" xmlUrl="https://example.com/feed-$i.xml" />""")
            }
            append("</body></opml>")
        }

        val entries = OpmlParser.parseWithParser(
            StaxXmlPullParserAdapter(ByteArrayInputStream(opml.toByteArray(StandardCharsets.UTF_8))),
        )

        assertEquals(OpmlParser.MAX_OPML_ENTRIES, entries.size)
        assertEquals(500, entries.size)
        assertEquals("https://example.com/feed-1.xml", entries.first().feedUrl)
        assertEquals("https://example.com/feed-500.xml", entries.last().feedUrl)
    }

    @Test
    fun rssParseStreaming_capsOversizedTitleAndGuidAtMaxMetaFieldChars() {
        val oversizedChannelTitle = "C".repeat(10_000)
        val oversizedChannelLink = "https://example.com/" + "p".repeat(5_000)
        val oversizedAuthor = "A".repeat(10_000)
        val oversizedEpisodeTitle = "T".repeat(10_000)
        val oversizedGuid = "G".repeat(10_000)

        val rssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>$oversizedChannelTitle</title>
                <link>$oversizedChannelLink</link>
                <itunes:author>$oversizedAuthor</itunes:author>
                <description>Normal description</description>
                <item>
                  <title>$oversizedEpisodeTitle</title>
                  <guid>$oversizedGuid</guid>
                  <enclosure url="https://example.com/ep1.mp3" type="audio/mpeg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        var header: ParsedChannelHeader? = null
        val episodes = mutableListOf<ParsedEpisode>()
        RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(rssXml.toByteArray(StandardCharsets.UTF_8))),
            options = RssParseOptions(),
            onHeader = { header = it },
            onEpisodeBatch = { episodes.addAll(it) },
        )

        assertNotNull(header)
        assertTrue(header!!.title.length <= 2_048)
        assertTrue((header!!.websiteUrl?.length ?: 0) <= 2_048)
        assertTrue(header!!.author.length <= 2_048)

        assertEquals(1, episodes.size)
        assertTrue(episodes[0].title.length <= 2_048)
        assertTrue(episodes[0].guid.length <= 2_048)
        assertTrue(episodes[0].title.endsWith("…"))
        assertTrue(episodes[0].guid.endsWith("…"))
    }

    private class StaxXmlPullParserAdapter(inputStream: InputStream) : XmlPullParser {
        private val reader: XMLStreamReader = XMLInputFactory.newInstance().apply {
            setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true)
            runCatching { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
            runCatching { setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false) }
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
