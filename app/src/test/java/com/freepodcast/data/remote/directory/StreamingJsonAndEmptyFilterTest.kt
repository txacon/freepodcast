package com.freepodcast.data.remote.directory

import com.freepodcast.core.network.OkHttpFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class StreamingJsonAndEmptyFilterTest {

    @Test
    fun parseMetadataStream_400Files_retainsOnlyAudioAndBuildsExactSortedChapters() {
        val nonAudioExtensions = listOf(".png", ".xml", ".torrent", ".afpk")
        val fileEntries = ArrayList<String>(400)

        // Add 340 non-audio metadata/derivative files.
        for (i in 1..340) {
            val ext = nonAudioExtensions[(i - 1) % nonAudioExtensions.size]
            fileEntries.add(
                """{"name":"thumb_$i$ext","format":"Metadata","size":"1024"}""",
            )
        }

        // Add 40 MP3 chapters in reverse order + 20 OGG derivatives (60 audio files total).
        for (track in 40 downTo 1) {
            val padded = track.toString().padStart(2, '0')
            fileEntries.add(
                """{"name":"book_ch$padded.mp3","format":"VBR MP3","title":"Chapter $track","track":"$track","length":"120.5","size":"2048000"}""",
            )
        }
        for (track in 1..20) {
            val padded = track.toString().padStart(2, '0')
            fileEntries.add(
                """{"name":"book_ch$padded.ogg","format":"Ogg Vorbis","title":"Chapter $track","track":"$track","length":"120.5","size":"1536000"}""",
            )
        }

        assertEquals(400, fileEntries.size)

        val jsonPayload = """
            {
              "metadata": {
                "identifier": "moby_dick_librivox",
                "title": "Moby Dick",
                "creator": "Herman Melville",
                "description": ["Classic novel"],
                "language": "eng"
              },
              "files": [${fileEntries.joinToString(",")}]
            }
        """.trimIndent()

        val response = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(jsonPayload.toByteArray(Charsets.UTF_8)),
        )

        assertEquals("moby_dick_librivox", response.metadata.identifier)
        assertEquals("Moby Dick", response.metadata.title.firstArchiveString())
        assertEquals("Herman Melville", response.metadata.creator.firstArchiveString())
        assertEquals(60, response.files.size)
        assertTrue(
            response.files.all { file ->
                val lower = file.name.lowercase()
                lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".m4b")
            },
        )

        val feed = DirectoryRanker.buildArchiveAudiobookChapters(
            identifier = "moby_dick_librivox",
            meta = response,
        )

        assertEquals("Moby Dick", feed.title)
        assertEquals("Herman Melville", feed.author)
        assertEquals(40, feed.episodes.size)
        for (track in 1..40) {
            val padded = track.toString().padStart(2, '0')
            val episode = feed.episodes[track - 1]
            assertEquals("Chapter $track", episode.title)
            assertEquals("archive:moby_dick_librivox:book_ch$padded.mp3", episode.guid)
            assertEquals(
                "https://archive.org/download/moby_dick_librivox/book_ch$padded.mp3",
                episode.audioUrl,
            )
            assertEquals("audio/mpeg", episode.mimeType)
            assertEquals(120_500L, episode.durationMs)
        }
    }

    @Test
    fun parseMetadataStream_caseInsensitiveAudioRetentionAndJunkExclusion() {
        val jsonPayload = """
            {
              "metadata": { "identifier": "case_test" },
              "files": [
                {"name": "part1.MP3", "format": "VBR MP3"},
                {"name": "part2.M4B", "format": "MPEG-4 Audio"},
                {"name": "part3.OGG", "format": "Ogg Vorbis"},
                {"name": "._part1.mp3", "format": "AppleDouble"},
                {"name": "__MACOSX/part1.mp3", "format": "Resource Fork"},
                {"name": "cover.JPG", "format": "JPEG"},
                {"name": "archive.sqlite", "format": "SQLite"},
                {"name": "notes.txt", "format": "Text"},
                {"name": "bundle.zip", "format": "ZIP"}
              ]
            }
        """.trimIndent()

        val response = ArchiveMetadataStreamParser.parseMetadataStream(
            ByteArrayInputStream(jsonPayload.toByteArray(Charsets.UTF_8)),
        )

        assertEquals(
            listOf("part1.MP3", "part2.M4B", "part3.OGG"),
            response.files.map { it.name },
        )
    }

    @Test(expected = IOException::class)
    fun parseMetadataStream_enforcesMaxBytesCap() {
        val padding = "x".repeat(256)
        val jsonPayload = """{"metadata":{"identifier":"big","title":"$padding"},"files":[]}"""
        ArchiveMetadataStreamParser.parseMetadataStream(
            inputStream = ByteArrayInputStream(jsonPayload.toByteArray(Charsets.UTF_8)),
            maxBytes = 64L,
        )
    }

    @Test
    fun directoryDtos_deserializeEpisodeCountAndHealthFields() {
        val itunesJson = """
            {
              "results": [
                {
                  "collectionId": 101,
                  "collectionName": "Zero Ep Show",
                  "artistName": "Host A",
                  "feedUrl": "https://example.com/zero.xml",
                  "trackCount": 0
                },
                {
                  "collectionId": 102,
                  "collectionName": "Active Show",
                  "artistName": "Host B",
                  "feedUrl": "https://example.com/active.xml"
                }
              ]
            }
        """.trimIndent()
        val itunes = OkHttpFactory.json.decodeFromString(ItunesSearchResponse.serializer(), itunesJson)
        assertEquals(2, itunes.results.size)
        assertEquals(0, itunes.results[0].trackCount)
        assertNull(itunes.results[1].trackCount)

        val fyydJson = """
            {
              "data": [
                {
                  "title": "Dead Fyyd Feed",
                  "xmlURL": "https://example.com/dead.xml",
                  "ecount": 0,
                  "status": 3
                },
                {
                  "title": "Live Fyyd Feed",
                  "xmlURL": "https://example.com/live.xml",
                  "ecount": 42,
                  "status": 0
                }
              ]
            }
        """.trimIndent()
        val fyyd = OkHttpFactory.json.decodeFromString(FyydSearchResponse.serializer(), fyydJson)
        assertEquals(0, fyyd.data[0].ecount)
        assertEquals(3, fyyd.data[0].status)
        assertEquals(42, fyyd.data[1].ecount)
        assertEquals(0, fyyd.data[1].status)

        val piJson = """
            {
              "feeds": [
                {
                  "title": "Dead PI Feed",
                  "author": "Author A",
                  "url": "https://example.com/pi-dead.xml",
                  "episodeCount": 0,
                  "dead": 1
                },
                {
                  "title": "Healthy PI Feed",
                  "author": "Author B",
                  "url": "https://example.com/pi-live.xml",
                  "episodeCount": 120
                }
              ]
            }
        """.trimIndent()
        val pi = OkHttpFactory.json.decodeFromString(PodcastIndexSearchResponse.serializer(), piJson)
        assertEquals(0, pi.feeds[0].episodeCount)
        assertEquals(1, pi.feeds[0].dead)
        assertEquals(120, pi.feeds[1].episodeCount)
        assertEquals(0, pi.feeds[1].dead)

        val librivoxJson = """
            {
              "books": [
                {
                  "id": "1",
                  "title": "Empty Book",
                  "num_sections": "0"
                },
                {
                  "id": "2",
                  "title": "Full Book",
                  "num_sections": "24"
                },
                {
                  "id": "3",
                  "title": "Missing Sections"
                }
              ]
            }
        """.trimIndent()
        val librivox = OkHttpFactory.json.decodeFromString(LibriVoxResponse.serializer(), librivoxJson)
        assertEquals("0", librivox.books[0].numSections)
        assertEquals("24", librivox.books[1].numSections)
        assertNull(librivox.books[2].numSections)
    }
}
