package com.freepodcast.data.remote.directory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenDirectoryResolversTest {

    @Test
    fun normalizeDiscoveredHosts_acceptsValidMirrorsStripsTrailingDotAndLowercases() {
        val result = RadioBrowserServerDiscovery.normalizeDiscoveredHosts(
            hostNames = listOf(
                "  DE1.api.radio-browser.info. ",
                "nl2.API.RADIO-BROWSER.INFO",
            ),
            fallbackMirrors = emptyList(),
        )

        assertEquals(
            listOf(
                "https://de1.api.radio-browser.info/",
                "https://nl2.api.radio-browser.info/",
            ),
            result,
        )
    }

    @Test
    fun normalizeDiscoveredHosts_rejectsDiscoveryHostBlankAndRawIpLiterals() {
        val result = RadioBrowserServerDiscovery.normalizeDiscoveredHosts(
            hostNames = listOf(
                "",
                "   ",
                "all.api.radio-browser.info",
                "ALL.api.radio-browser.info.",
                "192.168.1.1",
                "91.132.145.114",
                "2001:41d0:304:200::6081",
                ".api.radio-browser.info",
                "evil.example.com",
                "fi1.api.radio-browser.info",
            ),
            fallbackMirrors = emptyList(),
        )

        assertEquals(listOf("https://fi1.api.radio-browser.info/"), result)
    }

    @Test
    fun normalizeDiscoveredHosts_deduplicatesAndAppendsFallbacksWhenEmptyOrPartial() {
        val emptyInput = RadioBrowserServerDiscovery.normalizeDiscoveredHosts(emptyList())
        assertEquals(RadioBrowserServerDiscovery.FALLBACK_MIRRORS, emptyInput)

        val partialInput = RadioBrowserServerDiscovery.normalizeDiscoveredHosts(
            hostNames = listOf(
                "nl1.api.radio-browser.info.",
                "fr1.api.radio-browser.info",
                "nl1.api.radio-browser.info",
            ),
        )

        assertEquals(
            listOf(
                "https://nl1.api.radio-browser.info/",
                "https://fr1.api.radio-browser.info/",
                "https://de1.api.radio-browser.info/",
                "https://fi1.api.radio-browser.info/",
                "https://at1.api.radio-browser.info/",
            ),
            partialInput,
        )
    }

    @Test
    fun resolveFromChannel_returnsNullForBlankChannelId() {
        assertNull(SomaFmStreamResolver.resolveFromChannel("", emptyList()))
        assertNull(SomaFmStreamResolver.resolveFromChannel("   ", emptyList()))
    }

    @Test
    fun resolveFromChannel_directAudioUrlWinsOverPlaylistFiles() {
        val playlists = listOf(
            SomaFmPlaylistDto(
                url = "https://somafm.com/groovesalad.pls",
                format = "aac",
                quality = "highest",
            ),
            SomaFmPlaylistDto(
                url = "https://somafm.com/m3u/groovesalad.m3u",
                format = "mp3",
                quality = "high",
            ),
            SomaFmPlaylistDto(
                url = "https://ice4.somafm.com/groovesalad-128-mp3",
                format = "mp3",
                quality = "high",
            ),
        )

        val resolved = SomaFmStreamResolver.resolveFromChannel("groovesalad", playlists)!!
        assertEquals("https://ice4.somafm.com/groovesalad-128-mp3", resolved.streamUrl)
        assertEquals("MP3", resolved.codec)
        assertEquals(128, resolved.bitrateKbps)
    }

    @Test
    fun resolveFromChannel_prefersHighestAacOverLowMp3AmongDirectUrls() {
        val playlists = listOf(
            SomaFmPlaylistDto(
                url = "https://ice1.somafm.com/dronezone-64-mp3",
                format = "mp3",
                quality = "low",
            ),
            SomaFmPlaylistDto(
                url = "https://ice6.somafm.com/dronezone-128-mp3",
                format = "mp3",
                quality = "highest",
            ),
            SomaFmPlaylistDto(
                url = "https://ice2.somafm.com/dronezone-64-aac",
                format = "aacp",
                quality = "low",
            ),
            SomaFmPlaylistDto(
                url = "https://ice4.somafm.com/dronezone-128-aac",
                format = "aac",
                quality = "highest",
            ),
        )

        val resolved = SomaFmStreamResolver.resolveFromChannel("dronezone", playlists)!!
        assertEquals("https://ice4.somafm.com/dronezone-128-aac", resolved.streamUrl)
        assertEquals("AAC", resolved.codec)
        assertEquals(128, resolved.bitrateKbps)
    }

    @Test
    fun resolveFromChannel_fallsBackToIcecastPoolWhenOnlyPlsEntriesExist() {
        val playlists = listOf(
            SomaFmPlaylistDto(
                url = "https://somafm.com/defcon130.pls",
                format = "mp3",
                quality = "highest",
            ),
            SomaFmPlaylistDto(
                url = "https://somafm.com/defcon64.pls",
                format = "aacp",
                quality = "low",
            ),
        )

        val resolved = SomaFmStreamResolver.resolveFromChannel("defcon", playlists)!!
        assertEquals("AAC", resolved.codec)
        assertEquals(64, resolved.bitrateKbps)
        assertTrue(resolved.streamUrl.endsWith("/defcon-64-aac"))
        assertTrue(
            SomaFmStreamResolver.FALLBACK_ICE_HOSTS.any { host ->
                resolved.streamUrl == "https://$host/defcon-64-aac"
            },
        )
    }

    @Test
    fun resolveFromChannel_handlesEmptyPlaylistsAndMp3OnlyPlaylistsSafely() {
        val emptyResolved = SomaFmStreamResolver.resolveFromChannel("spacestation", emptyList())!!
        assertEquals("AAC", emptyResolved.codec)
        assertEquals(128, emptyResolved.bitrateKbps)
        assertTrue(emptyResolved.streamUrl.endsWith("/spacestation-128-aac"))

        val mp3Only = SomaFmStreamResolver.resolveFromChannel(
            channelId = "bootliquor",
            playlists = listOf(
                SomaFmPlaylistDto(
                    url = "https://somafm.com/bootliquor.pls",
                    format = "mp3",
                    quality = "highest",
                ),
            ),
        )!!
        assertEquals("MP3", mp3Only.codec)
        assertEquals(128, mp3Only.bitrateKbps)
        assertTrue(mp3Only.streamUrl.endsWith("/bootliquor-128-mp3"))
    }

    @Test
    fun resolveFromChannel_distributesChannelsAcrossHostsAndHonorsHostIndex() {
        val channels = listOf(
            "groovesalad",
            "dronezone",
            "lush",
            "defcon",
            "spacestation",
            "secretagent",
            "indiepop",
            "beatblender",
            "suburbsofgoa",
            "deepspaceone",
        )
        val hostsUsed = channels.mapTo(mutableSetOf()) { id ->
            val url = SomaFmStreamResolver.resolveFromChannel(id, emptyList())!!.streamUrl
            url.removePrefix("https://").substringBefore('/')
        }
        assertTrue("Expected multiple icecast hosts to be used, got $hostsUsed", hostsUsed.size >= 2)

        val host0 = SomaFmStreamResolver.resolveFromChannel("groovesalad", emptyList(), hostIndex = 0)!!.streamUrl
        val host1 = SomaFmStreamResolver.resolveFromChannel("groovesalad", emptyList(), hostIndex = 1)!!.streamUrl
        assertTrue(host0 != host1)
    }

    @Test
    fun parseFirstStreamFromPls_parsesFileEntryCaseInsensitivelyAndIgnoresMetadata() {
        val pls = """
            [playlist]
            # SomaFM stream list
            ; generated header
            NumberOfEntries=2
            Title1=SomaFM: Groove Salad
            file1 = https://ice4.somafm.com/groovesalad-128-aac
            Length1=-1
            File2=https://ice2.somafm.com/groovesalad-128-aac
            Version=2
        """.trimIndent()

        assertEquals(
            "https://ice4.somafm.com/groovesalad-128-aac",
            SomaFmStreamResolver.parseFirstStreamFromPls(pls),
        )
    }

    @Test
    fun parseFirstStreamFromPls_returnsNullOnBlankOrMalformedInput() {
        assertNull(SomaFmStreamResolver.parseFirstStreamFromPls(""))
        assertNull(SomaFmStreamResolver.parseFirstStreamFromPls("   \n  "))
        assertNull(
            SomaFmStreamResolver.parseFirstStreamFromPls(
                """
                [playlist]
                NumberOfEntries=1
                File1=ftp://invalid.example.com/stream
                Title1=Invalid
                """.trimIndent(),
            ),
        )
    }
}
