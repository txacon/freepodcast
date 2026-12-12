package com.freepodcast.core

import com.freepodcast.core.backup.BackupBookmark
import com.freepodcast.core.backup.BackupEpisodeProgress
import com.freepodcast.core.backup.BackupEpisodeStub
import com.freepodcast.core.backup.BackupSettings
import com.freepodcast.core.backup.BackupSubscription
import com.freepodcast.core.backup.FreePodcastBackupPayload
import com.freepodcast.core.network.BoundedInputStream
import com.freepodcast.core.network.StreamSizeLimitExceededException
import com.freepodcast.core.util.DeepLinkParser
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import com.freepodcast.data.remote.directory.ArchiveMetadataStreamParser
import com.freepodcast.data.remote.directory.DirectoryRanker
import com.freepodcast.data.remote.directory.firstArchiveString
import com.freepodcast.data.remote.rss.OpmlParser
import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.RssFeedParser
import com.freepodcast.data.remote.rss.RssParseOptions
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/**
 * JVM regression suite covering parser tolerance, streaming memory bounds,
 * serialization resilience, and deep-link validation across core utilities.
 */
class CoreResilienceTest {

    private val backupJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    // --- 1. RSS parser tolerance (RssFeedParser) ---

    @Test
    fun rssParser_truncatedXmlMidEpisode_recoversValidEpisodesAndFailsCleanly() {
        val truncatedXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
              <channel>
                <title>Resilient Show</title>
                <item>
                  <guid>ep-1</guid>
                  <title>First Valid Episode</title>
                  <pubDate>Mon, 15 Jan 2024 08:30:00 +0000</pubDate>
                  <itunes:duration>15:00</itunes:duration>
                  <enclosure url="https://example.com/ep1.mp3" type="audio/mpeg" />
                </item>
                <item>
                  <guid>ep-2</guid>
                  <title>Second Valid Episode</title>
                  <pubDate>Tue, 16 Jan 2024 08:30:00 +0000</pubDate>
                  <itunes:duration>01:02:03</itunes:duration>
                  <enclosure url="https://example.com/ep2.mp3" type="audio/mpeg" />
                </item>
                <item>
                  <guid>ep-3</guid>
                  <title>Truncated Mid-Tag
        """.trimIndent()

        val recovered = mutableListOf<ParsedEpisode>()
        var caught: Throwable? = null
        try {
            RssFeedParser.parseStreamingWithParser(
                parser = StaxXmlPullParserAdapter(
                    ByteArrayInputStream(truncatedXml.toByteArray(StandardCharsets.UTF_8)),
                ),
                options = RssParseOptions(batchSize = 1),
                onEpisodeBatch = { recovered.addAll(it) },
            )
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue("Expected XmlPullParserException on truncated XML", caught is XmlPullParserException)
        assertEquals(listOf("ep-1", "ep-2"), recovered.map { it.guid })
        assertEquals(900_000L, recovered[0].durationMs)
        assertEquals(3_723_000L, recovered[1].durationMs)
    }

    @Test
    fun rssParser_itemMissingEnclosure_isSkippedWhileValidEpisodesContinue() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
              <channel>
                <title>Partial Enclosure Feed</title>
                <item>
                  <guid>text-only-post</guid>
                  <title>Announcement Without Audio</title>
                  <description>No enclosure tag</description>
                </item>
                <item>
                  <guid>blank-enclosure</guid>
                  <title>Blank Audio URL</title>
                  <enclosure url="   " type="audio/mpeg" />
                </item>
                <item>
                  <guid>valid-audio</guid>
                  <title>Playable Episode</title>
                  <enclosure url="https://example.com/playable.mp3" type="audio/mpeg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val emitted = mutableListOf<ParsedEpisode>()
        val summary = RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8))),
            options = RssParseOptions(),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertEquals(1, summary.emittedEpisodes)
        assertEquals(listOf("valid-audio"), emitted.map { it.guid })
    }

    @Test
    fun rssParser_dirtyHtmlEntitiesAndUnclosedTags_preserveBoundedTextWithoutCrashing() {
        val dirtyLongNotes = buildString {
            append("<div class=\"notes\"><p>Intro &nbsp; &mdash; &#8217;unclosed <b><i>bold")
            repeat(20) { idx ->
                append("<p>Segment $idx &amp; <a href=\"https://example.com/$idx\">link > text")
            }
        }
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/">
              <channel>
                <title>HTML Mess Show</title>
                <item>
                  <guid>ep-desc-entities</guid>
                  <title>Escaped Description</title>
                  <description>&lt;p&gt;Rock &amp;amp; &quot;Roll&quot; &apos;Live&apos; &lt;b&gt;unclosed</description>
                  <enclosure url="https://example.com/1.mp3" type="audio/mpeg" />
                </item>
                <item>
                  <guid>ep-cdata-dirty</guid>
                  <title>Dirty CDATA Content</title>
                  <description>Fallback description</description>
                  <content:encoded><![CDATA[$dirtyLongNotes]]></content:encoded>
                  <enclosure url="https://example.com/2.mp3" type="audio/mpeg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val emitted = mutableListOf<ParsedEpisode>()
        RssFeedParser.parseStreamingWithParser(
            parser = StaxXmlPullParserAdapter(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8))),
            options = RssParseOptions(maxDescriptionChars = 140),
            onEpisodeBatch = { emitted.addAll(it) },
        )

        assertEquals(2, emitted.size)
        val firstDesc = emitted[0].descriptionHtml
        assertTrue(firstDesc.contains("Rock &amp; \"Roll\" 'Live'"))
        assertTrue(firstDesc.length <= 140)

        val secondDesc = emitted[1].descriptionHtml
        assertTrue(secondDesc.isNotEmpty())
        assertTrue("Expected bounded <= 140 chars, got ${secondDesc.length}", secondDesc.length <= 140)
        assertTrue(secondDesc.endsWith("…"))
        assertFalse(secondDesc.contains("Fallback description"))
    }

    @Test
    fun rssParser_truncateHtmlGracefully_handlesUnclosedTagsQuotesAndTinyLimits() {
        assertEquals("", RssFeedParser.truncateHtmlGracefully("<p>Hello</p>", 0))
        assertEquals("…", RssFeedParser.truncateHtmlGracefully("<p>Hello</p>", 1))

        val quotedAttr = "<p>Read <a title=\"a > b\" href=\"https://example.com/very/long/path\">here</a> now</p>"
        val truncated = RssFeedParser.truncateHtmlGracefully(quotedAttr, 35)
        assertTrue(truncated.length <= 35)
        assertTrue(truncated.endsWith("…"))
        assertFalse(truncated.contains("<a"))

        val unclosedWithLt = "Check x < 5 and <b>unclosed bold text that keeps going for a while"
        val truncatedLt = RssFeedParser.truncateHtmlGracefully(unclosedWithLt, 28)
        assertTrue(truncatedLt.length <= 28)
        assertTrue(truncatedLt.endsWith("…"))
    }

    @Test
    fun rssParser_parsePubDate_supportsDiverseRfc2822Iso8601AndRejectsGarbageSafely() {
        val expectedUtcJan15 = Instant.parse("2024-01-15T08:30:00Z").toEpochMilli()

        // RFC-2822 numeric & named timezones
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 +0000"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 10:30:00 +0200"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 03:30:00 -0500"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 GMT"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 UTC"))
        assertTrue(RssFeedParser.parsePubDate("Mon, 15 Jan 2024 08:30:00 EST") > 0L)

        // ISO-8601 Z and offset
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("2024-01-15T08:30:00Z"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("2024-01-15T10:30:00+02:00"))
        assertEquals(expectedUtcJan15, RssFeedParser.parsePubDate("2024-01-15T03:30:00-05:00"))

        // Malformed / garbage dates -> 0L safely
        assertEquals(0L, RssFeedParser.parsePubDate(""))
        assertEquals(0L, RssFeedParser.parsePubDate("   \t  "))
        assertEquals(0L, RssFeedParser.parsePubDate("not-a-date-at-all"))
        assertEquals(0L, RssFeedParser.parsePubDate("2024-99-99T99:99:99Z"))
        assertEquals(0L, RssFeedParser.parsePubDate("Mon, 30 Feb 2024 08:30:00 GMT"))
    }

    @Test
    fun rssParser_parseDurationMs_supportsHmsMmSsRawSecondsAndInvalidStrings() {
        assertEquals(3_723_000L, RssFeedParser.parseDurationMs("01:02:03"))
        assertEquals(36_005_000L, RssFeedParser.parseDurationMs("10:00:05"))
        assertEquals(754_000L, RssFeedParser.parseDurationMs("12:34"))
        assertEquals(90_000L, RssFeedParser.parseDurationMs("01:30"))
        assertEquals(3_600_000L, RssFeedParser.parseDurationMs("3600"))
        assertEquals(45_000L, RssFeedParser.parseDurationMs("  45  "))
        assertEquals(0L, RssFeedParser.parseDurationMs("0"))

        // Invalid strings -> 0L safely
        assertEquals(0L, RssFeedParser.parseDurationMs(""))
        assertEquals(0L, RssFeedParser.parseDurationMs("   "))
        assertEquals(0L, RssFeedParser.parseDurationMs("invalid"))
        assertEquals(0L, RssFeedParser.parseDurationMs("12:xx"))
        assertEquals(0L, RssFeedParser.parseDurationMs("1:2:3:4"))
        assertEquals(0L, RssFeedParser.parseDurationMs("-42"))
        assertEquals(0L, RssFeedParser.parseDurationMs("12.34"))
    }

    @Test
    fun boundedInputStream_enforcesExactByteCapWithoutReadingUnboundedPayload() {
        // Synthetic 1 MiB payload wrapped with a 64-byte cap
        val hugePayload = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val underlyingCounter = CountingInputStream(ByteArrayInputStream(hugePayload))
        val bounded = BoundedInputStream(underlyingCounter, maxBytes = 64L)

        val buf = ByteArray(64)
        val firstRead = bounded.read(buf, 0, buf.size)
        assertEquals(64, firstRead)
        assertEquals(64L, bounded.bytesRead)
        assertEquals(64L, underlyingCounter.bytesRead)

        try {
            bounded.read()
            fail("Expected StreamSizeLimitExceededException on byte 65")
        } catch (e: StreamSizeLimitExceededException) {
            assertEquals(64L, e.maxBytes)
            assertEquals(65L, bounded.bytesRead)
        }

        // Underlying stream was stopped at byte 65 and never drained the 1 MiB payload
        assertEquals(65L, underlyingCounter.bytesRead)

        // Verify skip() also enforces the byte cap without draining underlying stream
        val skipCounter = CountingInputStream(ByteArrayInputStream(hugePayload))
        val boundedSkip = BoundedInputStream(skipCounter, maxBytes = 32L)
        try {
            boundedSkip.skip(10_000L)
            fail("Expected StreamSizeLimitExceededException on oversized skip")
        } catch (e: StreamSizeLimitExceededException) {
            assertEquals(32L, e.maxBytes)
            assertTrue(skipCounter.bytesRead <= 33L)
        }
    }

    // --- 2. Audiobook Archive JSON streaming (ArchiveMetadataStreamParser) ---

    @Test
    fun archiveMetadataStreamParser_missingOrEmptyFilesArray_returnsEmptyCleanly() {
        val missingFilesJson = """
            {
              "metadata": {
                "identifier": "book_missing_files",
                "title": "No Files Field",
                "creator": "Anonymous"
              }
            }
        """.trimIndent()

        val missingResp = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(missingFilesJson.toByteArray(StandardCharsets.UTF_8)),
        )
        assertEquals("book_missing_files", missingResp.metadata.identifier)
        assertEquals("No Files Field", missingResp.metadata.title.firstArchiveString())
        assertTrue(missingResp.files.isEmpty())

        val emptyFilesJson = """{"metadata":{"identifier":"empty_files"},"files":[]}"""
        val emptyResp = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(emptyFilesJson.toByteArray(StandardCharsets.UTF_8)),
        )
        assertTrue(emptyResp.files.isEmpty())
    }

    @Test
    fun archiveMetadataStreamParser_malformedJson_failsCleanlyWithSerializationException() {
        val malformedPayloads = listOf(
            """{"metadata":{"identifier":"broken"},"files":[{"name":"ch1.mp3"""",
            """{"metadata":{"identifier":"wrong_type"},"files":"not_an_array"}""",
            """not valid json at all""",
        )

        for (payload in malformedPayloads) {
            try {
                ArchiveMetadataStreamParser.parseMetadataStream(
                    ByteArrayInputStream(payload.toByteArray(StandardCharsets.UTF_8)),
                )
                fail("Expected SerializationException for malformed payload: $payload")
            } catch (_: SerializationException) {
                // Expected clean failure without OOM or NPE
            }
        }
    }

    @Test
    fun archiveMetadataStreamParser_skipsNonAudioFilesAndKeepsOrderedAudioChapters() {
        val jsonPayload = """
            {
              "metadata": {
                "identifier": "don_quixote_audio",
                "title": "Don Quixote",
                "creator": "Miguel de Cervantes"
              },
              "files": [
                {"name": "cover.jpg", "format": "JPEG"},
                {"name": "don_quixote_meta.xml", "format": "Metadata"},
                {"name": "don_quixote.sqlite", "format": "SQLite"},
                {"name": "waveform.png", "format": "PNG"},
                {"name": "._ch01.mp3", "format": "AppleDouble"},
                {"name": "__MACOSX/ch02.mp3", "format": "Resource Fork"},
                {"name": "ch03.mp3", "format": "VBR MP3", "title": "Chapter 3", "track": "3", "length": "90"},
                {"name": "ch01.mp3", "format": "VBR MP3", "title": "Chapter 1", "track": "1", "length": "120"},
                {"name": "ch02.mp3", "format": "VBR MP3", "title": "Chapter 2", "track": "2", "length": "105"}
              ]
            }
        """.trimIndent()

        val parsed = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(jsonPayload.toByteArray(StandardCharsets.UTF_8)),
        )

        assertEquals(listOf("ch03.mp3", "ch01.mp3", "ch02.mp3"), parsed.files.map { it.name })

        val chaptersFeed = DirectoryRanker.buildArchiveAudiobookChapters("don_quixote_audio", parsed)
        assertEquals(
            listOf("Chapter 1", "Chapter 2", "Chapter 3"),
            chaptersFeed.episodes.map { it.title },
        )
        assertEquals(listOf(120_000L, 105_000L, 90_000L), chaptersFeed.episodes.map { it.durationMs })
    }

    @Test
    fun archiveMetadataStreamParser_handlesSpecialUnicodeInTitlesAndCreators() {
        val jsonPayload = """
            {
              "metadata": {
                "identifier": "unicode_book_2025",
                "title": ["吾輩は猫である 🎙️", "I Am a Cat"],
                "creator": "夏目漱石 & José García — مؤلف"
              },
              "files": [
                {"name": "01_intro.mp3", "format": "VBR MP3", "title": "第一話 • Crónica العربية", "track": "1", "length": "60"}
              ]
            }
        """.trimIndent()

        val parsed = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(jsonPayload.toByteArray(StandardCharsets.UTF_8)),
        )

        assertEquals("吾輩は猫である 🎙️", parsed.metadata.title.firstArchiveString())
        assertEquals("夏目漱石 & José García — مؤلف", parsed.metadata.creator.firstArchiveString())
        assertEquals("第一話 • Crónica العربية", parsed.files.single().title)
    }

    // --- 3. OPML resilience (OpmlParser) ---

    @Test
    fun opmlParser_roundTripPreservesXmlSpecialCharsEmojiJapaneseArabicAndAccents() {
        val subscriptions = listOf(
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = """Tech & "Audio" <Show> 'Live'""",
                feedUrl = "https://example.com/feed.xml?a=1&b=2",
                websiteUrl = "https://example.com/site?q=<home>&lang='es'",
            ),
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "🎙️ 日本語ポッドキャスト • Crónica Café & Résumé",
                feedUrl = "https://jp.example.com/rss.xml",
                websiteUrl = "https://jp.example.com",
            ),
            SubscriptionEntity(
                sourceType = SourceType.PODCAST,
                title = "بودكاست الثقافة والعلوم — العربية",
                feedUrl = "https://ar.example.com/feed.xml",
                websiteUrl = null,
            ),
        )

        val exportedXml = OpmlParser.export(subscriptions)
        val parsedEntries = OpmlParser.parseWithParser(
            StaxXmlPullParserAdapter(ByteArrayInputStream(exportedXml.toByteArray(StandardCharsets.UTF_8))),
        )

        assertEquals(3, parsedEntries.size)
        assertEquals("""Tech & "Audio" <Show> 'Live'""", parsedEntries[0].title)
        assertEquals("https://example.com/feed.xml?a=1&b=2", parsedEntries[0].feedUrl)
        assertEquals("https://example.com/site?q=<home>&lang='es'", parsedEntries[0].websiteUrl)

        assertEquals("🎙️ 日本語ポッドキャスト • Crónica Café & Résumé", parsedEntries[1].title)
        assertEquals("https://jp.example.com/rss.xml", parsedEntries[1].feedUrl)
        assertEquals("https://jp.example.com", parsedEntries[1].websiteUrl)

        assertEquals("بودكاست الثقافة والعلوم — العربية", parsedEntries[2].title)
        assertEquals("https://ar.example.com/feed.xml", parsedEntries[2].feedUrl)
        assertNull(parsedEntries[2].websiteUrl)
    }

    @Test
    fun opmlParser_corruptEmptyAndNonOpmlInput_returnsEmptyOrCleanExceptionWithoutOom() {
        val nonOpmlXml = """<?xml version="1.0" encoding="UTF-8"?><html><body><p>Not OPML</p></body></html>"""
        val nonOpmlEntries = OpmlParser.parseWithParser(
            StaxXmlPullParserAdapter(ByteArrayInputStream(nonOpmlXml.toByteArray(StandardCharsets.UTF_8))),
        )
        assertTrue(nonOpmlEntries.isEmpty())

        val missingXmlUrlOpml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="Folder" title="Folder">
                  <outline type="rss" text="No URL" xmlUrl="   " />
                </outline>
              </body>
            </opml>
        """.trimIndent()
        val missingUrlEntries = OpmlParser.parseWithParser(
            StaxXmlPullParserAdapter(ByteArrayInputStream(missingXmlUrlOpml.toByteArray(StandardCharsets.UTF_8))),
        )
        assertTrue(missingUrlEntries.isEmpty())

        for (badInput in listOf("", "   ", "<opml><body><outline xmlUrl=\"https://example.com/a.xml")) {
            try {
                OpmlParser.parseWithParser(
                    StaxXmlPullParserAdapter(ByteArrayInputStream(badInput.toByteArray(StandardCharsets.UTF_8))),
                )
                fail("Expected XmlPullParserException for corrupt/empty OPML: '$badInput'")
            } catch (_: XmlPullParserException) {
                // Clean failure without OOM or NPE
            }
        }
    }

    // --- 4. Backup JSON resilience (FreePodcastBackupPayload) ---

    @Test
    fun backupPayload_roundTripPreservesUnicodePrivateFlagsSkipBoundsBookmarksAndStubs() {
        val payload = FreePodcastBackupPayload(
            version = FreePodcastBackupPayload.BACKUP_SCHEMA_VERSION,
            exportedAt = 1_735_000_000_000L,
            settings = BackupSettings(
                defaultPlaybackSpeed = 1.35f,
                contentLanguages = listOf("ar", "es", "fr", "ja"),
                lastSleepTimerMinutes = 45,
            ),
            subscriptions = listOf(
                BackupSubscription(
                    sourceType = SourceType.PODCAST.name,
                    title = "Public Café 日本語 🎧",
                    author = "Elena & Raúl",
                    feedUrl = "https://example.com/public.xml",
                    isPrivate = false,
                    skipIntroSec = 15,
                    skipOutroSec = 30,
                    customOrder = 1,
                    preferredSpeed = 1.2f,
                    autoDownloadNew = true,
                ),
                BackupSubscription(
                    sourceType = SourceType.PODCAST.name,
                    title = "Private عضو خاص 🔒",
                    feedUrl = "https://member.example.com/private.xml",
                    isPrivate = true,
                    skipIntroSec = 45,
                    skipOutroSec = 60,
                    customOrder = 2,
                ),
            ),
            episodeProgress = listOf(
                BackupEpisodeProgress(
                    subscriptionFeedUrl = "https://member.example.com/private.xml",
                    episodeGuid = "priv-ep-1",
                    positionMs = 310_000L,
                    durationMs = 1_200_000L,
                    isPlayed = false,
                    lastPlayedAt = 1_734_999_000_000L,
                ),
            ),
            bookmarks = listOf(
                BackupBookmark(
                    subscriptionFeedUrl = "https://example.com/public.xml",
                    episodeGuid = "pub-ep-1",
                    positionMs = 95_000L,
                    note = "ملاحظة مهمة • Key quote ✨",
                    createdAt = 1_734_998_000_000L,
                ),
            ),
            episodeStubs = listOf(
                BackupEpisodeStub(
                    subscriptionFeedUrl = "https://example.com/public.xml",
                    guid = "pub-ep-1",
                    title = "Épisode spécial — 第1回",
                    audioUrl = "https://cdn.example.com/pub-ep-1.mp3",
                    mimeType = "audio/mpeg",
                    durationMs = 2_400_000L,
                    publishedAt = 1_734_900_000_000L,
                    artworkUrl = "https://cdn.example.com/art.jpg",
                ),
            ),
        )

        val encoded = backupJson.encodeToString(FreePodcastBackupPayload.serializer(), payload)
        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), encoded)

        assertEquals(payload, decoded)
        assertFalse(decoded.subscriptions[0].isPrivate)
        assertTrue(decoded.subscriptions[1].isPrivate)
        assertEquals(15, decoded.subscriptions[0].skipIntroSec)
        assertEquals(30, decoded.subscriptions[0].skipOutroSec)
        assertEquals(45, decoded.subscriptions[1].skipIntroSec)
        assertEquals(60, decoded.subscriptions[1].skipOutroSec)
        assertEquals("ملاحظة مهمة • Key quote ✨", decoded.bookmarks.single().note)
        assertEquals("Épisode spécial — 第1回", decoded.episodeStubs.single().title)
    }

    @Test
    fun backupPayload_corruptJsonThrowsSerializationExceptionAndIgnoresUnknownFutureFields() {
        val corruptPayloads = listOf(
            "",
            "{not valid json",
            """{"version":"not_an_integer"}""",
            """{"version":2,"subscriptions":[{""",
        )
        for (corrupt in corruptPayloads) {
            try {
                backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), corrupt)
                fail("Expected SerializationException for corrupt backup JSON: $corrupt")
            } catch (_: SerializationException) {
                // Expected clean SerializationException
            }
        }

        val futureJson = """
            {
              "version": 99,
              "exportedAt": 1750000000000,
              "futureExperimentalObject": {"alpha": [1, 2, 3]},
              "settings": {
                "wifiOnlyDownloadsAndSync": false,
                "futureCodecPreference": "OPUS_HQ"
              },
              "subscriptions": [
                {
                  "title": "Future Show",
                  "feedUrl": "https://example.com/future.xml",
                  "isPrivate": true,
                  "skipIntroSec": 12,
                  "skipOutroSec": 24,
                  "futureTagList": ["tech", "ai"]
                }
              ],
              "bookmarks": [
                {
                  "subscriptionFeedUrl": "https://example.com/future.xml",
                  "episodeGuid": "ep-future",
                  "positionMs": 12000,
                  "futureColorHex": "#FF00FF"
                }
              ],
              "episodeStubs": [
                {
                  "subscriptionFeedUrl": "https://example.com/future.xml",
                  "guid": "ep-future",
                  "title": "Future Ep",
                  "audioUrl": "https://example.com/ep.mp3",
                  "futureTranscriptUrl": "https://example.com/ep.vtt"
                }
              ]
            }
        """.trimIndent()

        val decoded = backupJson.decodeFromString(FreePodcastBackupPayload.serializer(), futureJson)
        assertEquals(99, decoded.version)
        assertFalse(decoded.settings.wifiOnlyDownloadsAndSync)
        assertEquals(1, decoded.subscriptions.size)
        assertTrue(decoded.subscriptions.single().isPrivate)
        assertEquals(12, decoded.subscriptions.single().skipIntroSec)
        assertEquals(24, decoded.subscriptions.single().skipOutroSec)
        assertEquals(1, decoded.bookmarks.size)
        assertEquals(1, decoded.episodeStubs.size)
    }

    // --- 5. DeepLinkParser edge cases ---

    @Test
    fun deepLinkParser_preservesQueryParamsFragmentsAndTrimsWhitespaceForUppercaseSchemes() {
        assertEquals(
            "https://example.com/feed.xml?format=xml&limit=50",
            DeepLinkParser.normalizeFeedDeepLink("PCAST://example.com/feed.xml?format=xml&limit=50"),
        )
        assertEquals(
            "http://example.com/rss?format=xml&limit=50#episodes",
            DeepLinkParser.normalizeFeedDeepLink("  FEED://http://example.com/rss?format=xml&limit=50#episodes \t\n "),
        )
        assertEquals(
            "https://example.com/show.xml?format=xml&limit=50#top",
            DeepLinkParser.normalizeFeedDeepLink("ITPC://example.com/show.xml?format=xml&limit=50#top   "),
        )
        assertEquals(
            "https://example.com:8443/rss?format=xml&limit=50",
            DeepLinkParser.normalizeFeedDeepLink("PODCAST://example.com:8443/rss?format=xml&limit=50  "),
        )
    }

    @Test
    fun deepLinkParser_rejectsMalformedPortsEmptyHostsAndUserInfo() {
        // Malformed ports
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://example.com:abc/feed.xml"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("feed://example.com:-80/feed.xml"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("itpc://example.com:999999999999/feed.xml"))

        // Empty hosts
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast:///feed.xml"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("FEED://"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("ITPC://   "))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("podcast://https:///feed.xml"))

        // Embedded userinfo credentials
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://user:secret@example.com/feed.xml"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("feed://token@example.com/feed.xml"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("itpc://https://user:pass@example.com/feed.xml"))
    }

    @Test
    fun deepLinkParser_rejectsPrivateAndLocalIpsWhileAllowingPublicHosts() {
        val rejected = listOf(
            "pcast://127.0.0.1/feed.xml",
            "pcast://10.0.0.5/feed.xml",
            "pcast://192.168.1.1/feed.xml",
            "pcast://172.16.0.1/feed.xml",
            "pcast://172.31.255.254/feed.xml",
            "pcast://169.254.169.254/latest/meta-data",
            "pcast://100.64.0.1/feed.xml",
            "pcast://0.0.0.0/feed.xml",
            "feed://localhost/feed.xml",
            "feed://sub.localhost/feed.xml",
            "itpc://printer.local/feed.xml",
            "pcast://[::1]/feed.xml",
        )
        for (uri in rejected) {
            assertNull("Expected private/local URI to be rejected: $uri", DeepLinkParser.normalizeFeedDeepLink(uri))
        }

        assertEquals(
            "https://8.8.8.8/feed.xml?format=xml&limit=50",
            DeepLinkParser.normalizeFeedDeepLink("pcast://8.8.8.8/feed.xml?format=xml&limit=50"),
        )
        assertNotNull(DeepLinkParser.normalizeFeedDeepLink("feed://feeds.npr.org/510289/podcast.xml"))
    }

    // --- Local JVM test helpers ---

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

        override fun skip(n: Long): Long {
            val skipped = super.skip(n)
            if (skipped > 0L) bytesRead += skipped
            return skipped
        }
    }

    private class StaxXmlPullParserAdapter(inputStream: InputStream) : XmlPullParser {
        private val reader: XMLStreamReader = try {
            XMLInputFactory.newInstance().apply {
                setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true)
                runCatching { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
                runCatching { setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false) }
            }.createXMLStreamReader(inputStream)
        } catch (e: XMLStreamException) {
            throw XmlPullParserException(e.message ?: "Malformed XML header").apply { initCause(e) }
        }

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
            try {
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
            } catch (e: XMLStreamException) {
                throw XmlPullParserException(e.message ?: "XML parse error").apply { initCause(e) }
            }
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
                throw XmlPullParserException(
                    "Expected ($type,$namespace,$name), got ($eventType,${getNamespace()},${getName()})",
                )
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
