package com.freepodcast.data.remote.rss

import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.time.Instant
import javax.xml.parsers.DocumentBuilderFactory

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
}
