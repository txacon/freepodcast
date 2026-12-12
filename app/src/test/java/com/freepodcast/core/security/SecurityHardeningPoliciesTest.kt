package com.freepodcast.core.security

import com.freepodcast.core.security.AuthHeaderScopePolicy.ScopedAuthEntry
import com.freepodcast.core.util.DeepLinkParser
import com.freepodcast.playback.ControllerAccessLevel
import com.freepodcast.playback.MediaSessionAccessPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityHardeningPoliciesTest {

    // --- MediaSessionAccessPolicy.classifyController ---

    @Test
    fun classifyController_returnsInternalAppForOwnPackage() {
        val level = MediaSessionAccessPolicy.classifyController(
            callerPackage = "com.freepodcast",
            ownPackage = "com.freepodcast",
            callerUid = 10123,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        assertEquals(ControllerAccessLevel.INTERNAL_APP, level)
    }

    @Test
    fun classifyController_returnsTrustedSystemBrowserForMediaNotification() {
        val level = MediaSessionAccessPolicy.classifyController(
            callerPackage = null,
            ownPackage = "com.freepodcast",
            callerUid = 10123,
            isMediaNotification = true,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        assertEquals(ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER, level)
    }

    @Test
    fun classifyController_returnsTrustedSystemBrowserForAutomotiveAndCompanion() {
        val autoLevel = MediaSessionAccessPolicy.classifyController(
            callerPackage = "com.thirdparty.unlisted",
            ownPackage = "com.freepodcast",
            callerUid = 10200,
            isMediaNotification = false,
            isAutomotive = true,
            isAutoCompanion = false,
        )
        val companionLevel = MediaSessionAccessPolicy.classifyController(
            callerPackage = "com.thirdparty.unlisted",
            ownPackage = "com.freepodcast",
            callerUid = 10200,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = true,
        )
        assertEquals(ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER, autoLevel)
        assertEquals(ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER, companionLevel)
    }

    @Test
    fun classifyController_returnsTrustedSystemBrowserForSystemUid() {
        val level = MediaSessionAccessPolicy.classifyController(
            callerPackage = "com.vendor.unknown",
            ownPackage = "com.freepodcast",
            callerUid = 1000,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        assertEquals(ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER, level)
    }

    @Test
    fun classifyController_returnsTrustedSystemBrowserForTrustedSystemPackages() {
        val trustedPackages = listOf(
            "com.android.systemui",
            "com.google.android.googlequicksearchbox",
            "com.android.bluetooth",
            "com.google.android.bluetooth",
            "com.google.android.projection.gearhead",
            "com.google.android.wearable.app",
            "com.google.android.apps.wear.companion",
            "com.samsung.android.app.watchmanager",
            "com.hihonor.systemui",
            "com.huawei.systemui",
            "com.miui.systemui",
            "com.android.car.media",
            "com.android.car.radio",
        )
        for (pkg in trustedPackages) {
            val level = MediaSessionAccessPolicy.classifyController(
                callerPackage = pkg,
                ownPackage = "com.freepodcast",
                callerUid = 10500,
                isMediaNotification = false,
                isAutomotive = false,
                isAutoCompanion = false,
            )
            assertEquals("Expected TRUSTED_SYSTEM_BROWSER for $pkg", ControllerAccessLevel.TRUSTED_SYSTEM_BROWSER, level)
        }
    }

    @Test
    fun classifyController_rejectsUnknownThirdPartyAndNullOrBlankPackages() {
        val thirdParty = MediaSessionAccessPolicy.classifyController(
            callerPackage = "com.evil.scraper",
            ownPackage = "com.freepodcast",
            callerUid = 10501,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        val nullPkg = MediaSessionAccessPolicy.classifyController(
            callerPackage = null,
            ownPackage = "com.freepodcast",
            callerUid = 10501,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        val blankPkg = MediaSessionAccessPolicy.classifyController(
            callerPackage = "   ",
            ownPackage = "com.freepodcast",
            callerUid = 10501,
            isMediaNotification = false,
            isAutomotive = false,
            isAutoCompanion = false,
        )
        assertEquals(ControllerAccessLevel.REJECTED, thirdParty)
        assertEquals(ControllerAccessLevel.REJECTED, nullPkg)
        assertEquals(ControllerAccessLevel.REJECTED, blankPkg)
    }

    // --- MediaSessionAccessPolicy.isAllowedShowNotesLink ---

    @Test
    fun isAllowedShowNotesLink_allowsHttpAndHttpsLinks() {
        assertTrue(MediaSessionAccessPolicy.isAllowedShowNotesLink("https://example.com/notes"))
        assertTrue(MediaSessionAccessPolicy.isAllowedShowNotesLink("http://example.com/notes?ep=1"))
        assertTrue(MediaSessionAccessPolicy.isAllowedShowNotesLink("  HTTPS://Example.COM/show-notes#top  "))
    }

    @Test
    fun isAllowedShowNotesLink_rejectsDangerousOrNonWebSchemes() {
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("podcast://example.com/feed.xml"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("freepodcast://shortcut/resume"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("file:///data/data/com.freepodcast/files/secret"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("content://com.freepodcast.provider/db"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("javascript:alert(1)"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("tel:+15551234567"))
    }

    @Test
    fun isAllowedShowNotesLink_rejectsEmbeddedCredentialsAndInvalidUris() {
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("https://user:pass@example.com/notes"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("https:///missing-host"))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink(null))
        assertFalse(MediaSessionAccessPolicy.isAllowedShowNotesLink("   "))
    }

    // --- AuthHeaderScopePolicy ---

    @Test
    fun normalizeHttpsOriginAndPath_normalizesHostPortAndPathAndRejectsNonHttps() {
        assertEquals(
            "https://feeds.example.com" to "/vip/rss.xml",
            AuthHeaderScopePolicy.normalizeHttpsOriginAndPath("  HTTPS://Feeds.Example.COM:443/vip/rss.xml?token=1#frag  "),
        )
        assertEquals(
            "https://feeds.example.com:8443" to "/",
            AuthHeaderScopePolicy.normalizeHttpsOriginAndPath("https://feeds.example.com:8443"),
        )
        assertNull(AuthHeaderScopePolicy.normalizeHttpsOriginAndPath("http://feeds.example.com/rss.xml"))
        assertNull(AuthHeaderScopePolicy.normalizeHttpsOriginAndPath("file:///tmp/rss.xml"))
        assertNull(AuthHeaderScopePolicy.normalizeHttpsOriginAndPath("   "))
    }

    @Test
    fun directoryPathPrefix_andCanonicalHttpsUrlKey_produceExpectedValues() {
        assertEquals("/shows/vip/", AuthHeaderScopePolicy.directoryPathPrefix("/shows/vip/rss.xml"))
        assertEquals("/", AuthHeaderScopePolicy.directoryPathPrefix("/rss.xml"))
        assertEquals("/shows/vip/", AuthHeaderScopePolicy.directoryPathPrefix("/shows/vip/"))
        assertEquals(
            "https://feeds.example.com/shows/vip/rss.xml",
            AuthHeaderScopePolicy.canonicalHttpsUrlKey("HTTPS://Feeds.Example.COM:443/shows/vip/rss.xml?a=1#b"),
        )
        assertNull(AuthHeaderScopePolicy.canonicalHttpsUrlKey("http://feeds.example.com/shows/vip/rss.xml"))
    }

    @Test
    fun resolveHeaderForUrl_rejectsCleartextHttpEvenWhenHttpsEntryExists() {
        val entries = listOf(
            entry("https://private.example.com/rss.xml", "Basic secret-token"),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://private.example.com/rss.xml", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://private.example.com/audio/ep1.mp3", entries))
    }

    @Test
    fun resolveHeaderForUrl_rejectsPortMismatch() {
        val entries = listOf(
            entry("https://private.example.com/rss.xml", "Basic port443-token"),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://private.example.com:8443/rss.xml", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://private.example.com:8443/audio/ep1.mp3", entries))
    }

    @Test
    fun resolveHeaderForUrl_exactUrlMatchWinsOverPrefixAndOrigin() {
        val entries = listOf(
            entry("https://cdn.example.com/shows/vip/rss.xml", "Basic feed-specific"),
            entry("https://cdn.example.com/shows/vip/bonus.xml", "Basic bonus-specific"),
        )
        assertEquals(
            "Basic feed-specific",
            AuthHeaderScopePolicy.resolveHeaderForUrl("https://cdn.example.com/shows/vip/rss.xml?v=2", entries),
        )
        assertEquals(
            "Basic bonus-specific",
            AuthHeaderScopePolicy.resolveHeaderForUrl("https://cdn.example.com/shows/vip/bonus.xml", entries),
        )
    }

    @Test
    fun resolveHeaderForUrl_matchesLongestPathPrefixOnMultiTenantOrigin() {
        val entries = listOf(
            entry("https://hosting.example.com/shows/rss.xml", "Basic parent-show"),
            entry("https://hosting.example.com/shows/vip/rss.xml", "Basic vip-show"),
            entry("https://hosting.example.com/shows/other/rss.xml", "Basic other-show"),
        )
        assertEquals(
            "Basic vip-show",
            AuthHeaderScopePolicy.resolveHeaderForUrl("https://hosting.example.com/shows/vip/audio/ep1.mp3", entries),
        )
        assertEquals(
            "Basic other-show",
            AuthHeaderScopePolicy.resolveHeaderForUrl("https://hosting.example.com/shows/other/audio/ep2.mp3", entries),
        )
    }

    @Test
    fun resolveHeaderForUrl_doesNotLeakCredentialAcrossMultiTenantOriginUnrelatedPath() {
        val entries = listOf(
            entry("https://hosting.example.com/alice/rss.xml", "Basic alice-secret"),
            entry("https://hosting.example.com/bob/rss.xml", "Basic bob-secret"),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://hosting.example.com/charlie/ep1.mp3", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://hosting.example.com/public.mp3", entries))
    }

    @Test
    fun resolveHeaderForUrl_allowsSingleCredentialOriginFallbackForDedicatedHost() {
        val entries = listOf(
            entry("https://solo.example.com/rss.xml", "Bearer solo-token"),
        )
        assertEquals(
            "Bearer solo-token",
            AuthHeaderScopePolicy.resolveHeaderForUrl("https://solo.example.com/audio/ep1.mp3", entries),
        )
    }

    // --- DeepLinkParser ---

    @Test
    fun normalizeFeedDeepLink_preservesValidPublicPodcastSchemes() {
        assertEquals(
            "https://feeds.example.com/rss.xml",
            DeepLinkParser.normalizeFeedDeepLink("podcast://feeds.example.com/rss.xml"),
        )
        assertEquals(
            "https://feeds.example.com/pcast.xml",
            DeepLinkParser.normalizeFeedDeepLink("pcast://feeds.example.com/pcast.xml"),
        )
        assertEquals(
            "https://feeds.example.com/itpc.xml",
            DeepLinkParser.normalizeFeedDeepLink("itpc://feeds.example.com/itpc.xml"),
        )
        assertEquals(
            "http://172.32.0.1/feed.xml",
            DeepLinkParser.normalizeFeedDeepLink("feed://http://172.32.0.1/feed.xml"),
        )
    }

    @Test
    fun normalizeFeedDeepLink_rejectsEmbeddedUserInfoCredentials() {
        assertNull(DeepLinkParser.normalizeFeedDeepLink("pcast://user:pass@example.com/rss"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("feed://https://token@example.com/rss"))
        assertNull(DeepLinkParser.normalizeFeedDeepLink("podcast://@example.com/rss"))
    }

    @Test
    fun normalizeFeedDeepLink_rejectsLoopbackPrivateLinkLocalAndIpv6Hosts() {
        val blockedDeepLinks = listOf(
            "feed://localhost/rss",
            "feed://api.localhost/rss",
            "pcast://nas.local/rss",
            "podcast://127.0.0.1/rss",
            "podcast://0.0.0.0/rss",
            "pcast://10.0.0.5/rss",
            "pcast://192.168.1.1/rss",
            "feed://172.16.0.1/rss",
            "feed://172.31.255.1/rss",
            "podcast://169.254.169.254/latest/meta-data",
            "podcast://100.64.0.1/rss",
            "podcast://100.127.255.254/rss",
            "pcast://[::1]/rss",
            "pcast://[fe80::1]/rss",
        )
        for (raw in blockedDeepLinks) {
            assertNull("Expected rejection for $raw", DeepLinkParser.normalizeFeedDeepLink(raw))
        }
    }

    @Test
    fun isPrivateOrLocalHost_distinguishesPrivateRangesFromPublicAddresses() {
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("localhost"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("LOCALHOST."))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("printer.local"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("127.0.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("10.255.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("0.0.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("169.254.169.254"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("192.168.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("172.16.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("172.31.255.255"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("100.64.0.1"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("100.127.255.255"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("[::1]"))
        assertTrue(DeepLinkParser.isPrivateOrLocalHost("fe80::1"))

        assertFalse(DeepLinkParser.isPrivateOrLocalHost("feeds.example.com"))
        assertFalse(DeepLinkParser.isPrivateOrLocalHost("172.15.255.255"))
        assertFalse(DeepLinkParser.isPrivateOrLocalHost("172.32.0.1"))
        assertFalse(DeepLinkParser.isPrivateOrLocalHost("100.63.255.255"))
        assertFalse(DeepLinkParser.isPrivateOrLocalHost("100.128.0.1"))
        assertFalse(DeepLinkParser.isPrivateOrLocalHost("8.8.8.8"))
    }

    @Test
    fun resolveHeaderForUrl_returnsNullWhenPrefixMatchesConflictAtSameLength() {
        val entries = listOf(
            entry("https://shared.example.com/shows/a.xml", "Basic cred-a"),
            entry("https://shared.example.com/shows/b.xml", "Basic cred-b"),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://shared.example.com/shows/c.mp3", entries))
    }

    @Test
    fun normalizeOriginAndPath_handlesHttpAndHttpsDefaultPortsAndRejectsOtherSchemes() {
        assertEquals(
            Triple(false, "http://legacy.example.com", "/private.xml"),
            AuthHeaderScopePolicy.normalizeOriginAndPath("  HTTP://Legacy.Example.COM:80/private.xml?v=1#top "),
        )
        assertEquals(
            Triple(false, "http://legacy.example.com:8080", "/"),
            AuthHeaderScopePolicy.normalizeOriginAndPath("http://legacy.example.com:8080"),
        )
        assertEquals(
            Triple(true, "https://secure.example.com", "/rss.xml"),
            AuthHeaderScopePolicy.normalizeOriginAndPath("https://secure.example.com:443/rss.xml"),
        )
        assertNull(AuthHeaderScopePolicy.normalizeOriginAndPath("ftp://files.example.com/rss.xml"))
        assertNull(AuthHeaderScopePolicy.normalizeOriginAndPath("https:///missing-host.xml"))
    }

    @Test
    fun canonicalUrlKey_preservesSchemeSoHttpAndHttpsNeverCollide() {
        assertEquals(
            "http://example.com/feed.xml",
            AuthHeaderScopePolicy.canonicalUrlKey("HTTP://Example.COM:80/feed.xml?a=1"),
        )
        assertEquals(
            "https://example.com/feed.xml",
            AuthHeaderScopePolicy.canonicalUrlKey("https://Example.COM:443/feed.xml#frag"),
        )
    }

    @Test
    fun resolveHeaderForUrl_httpCredentialMatchesOnlyExactUrlWithZeroHostFallback() {
        val entries = listOf(
            entry("http://legacy.example.com/private.xml", "Basic legacy-secret"),
        )
        assertEquals(
            "Basic legacy-secret",
            AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com/private.xml", entries),
        )
        assertEquals(
            "Basic legacy-secret",
            AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com:80/private.xml?cache=bust", entries),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com/episode1.mp3", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com/other.xml", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("https://legacy.example.com/private.xml", entries))
    }

    @Test
    fun resolveHeaderForUrl_httpsCredentialNeverMatchesHttpEvenForExactSameHostAndPath() {
        val entries = listOf(
            entry("https://legacy.example.com/private.xml", "Basic https-only-secret"),
        )
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com/private.xml", entries))
        assertNull(AuthHeaderScopePolicy.resolveHeaderForUrl("http://legacy.example.com/episode1.mp3", entries))
    }

    @Test
    fun resolveNetworkHopAuthorization_stripsCredentialOnCrossDomainRedirect() {
        val entries = listOf(
            entry("https://private.example.com/rss.xml", "Basic private-secret"),
        )
        assertNull(
            AuthHeaderScopePolicy.resolveNetworkHopAuthorization(
                hopUrl = "https://cdn.other.com/episode1.mp3",
                existingAuthHeader = "Basic private-secret",
                hasExternalApiAuthMarker = false,
                entries = entries,
            ),
        )
    }

    @Test
    fun resolveNetworkHopAuthorization_stripsCredentialOnHttpsToHttpDowngradeRedirect() {
        val entries = listOf(
            entry("https://private.example.com/rss.xml", "Basic private-secret"),
        )
        assertNull(
            AuthHeaderScopePolicy.resolveNetworkHopAuthorization(
                hopUrl = "http://private.example.com/rss.xml",
                existingAuthHeader = "Basic private-secret",
                hasExternalApiAuthMarker = false,
                entries = entries,
            ),
        )
    }

    @Test
    fun resolveNetworkHopAuthorization_stripsCredentialOnSameHostCrossTenantRedirect() {
        val entries = listOf(
            entry("https://multi.com/showA/rss", "Basic showA-secret"),
            entry("https://multi.com/other/rss", "Basic other-secret"),
        )
        assertNull(
            AuthHeaderScopePolicy.resolveNetworkHopAuthorization(
                hopUrl = "https://multi.com/showB/ep.mp3",
                existingAuthHeader = "Basic showA-secret",
                hasExternalApiAuthMarker = false,
                entries = entries,
            ),
        )
    }

    @Test
    fun resolveNetworkHopAuthorization_preservesExternalApiAuthHeaderWhenMarkerPresent() {
        val entries = listOf(
            entry("https://private.example.com/rss.xml", "Basic private-secret"),
        )
        assertEquals(
            "sha1-podcast-index-signature",
            AuthHeaderScopePolicy.resolveNetworkHopAuthorization(
                hopUrl = "https://api.podcastindex.org/api/1.0/search/byterm",
                existingAuthHeader = "sha1-podcast-index-signature",
                hasExternalApiAuthMarker = true,
                entries = entries,
            ),
        )
    }

    private fun entry(rawUrl: String, header: String): ScopedAuthEntry {
        val (isHttps, origin, path) = AuthHeaderScopePolicy.normalizeOriginAndPath(rawUrl)!!
        return ScopedAuthEntry(
            canonicalUrl = "$origin$path",
            origin = origin,
            pathPrefix = if (isHttps) AuthHeaderScopePolicy.directoryPathPrefix(path) else "",
            header = header,
            isHttps = isHttps,
        )
    }
}
