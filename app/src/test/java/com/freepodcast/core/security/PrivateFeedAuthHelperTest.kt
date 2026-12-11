package com.freepodcast.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class PrivateFeedAuthHelperTest {

    @Test
    fun isLikelyPrivateFeedUrl_detectsQueryTokensHostsAndEmbeddedAuth() {
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://example.com/rss?auth=secret123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://example.com/rss?foo=1&Token=abc"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://example.com/rss?key=k123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://example.com/rss?pass=p123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://www.patreon.com/rss/creator?auth=xyz"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://news.substack.com/feed/podcast/123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://feeds.memberfulcontent.com/123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://feeds.supercast.com/shows/abc/feed"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://feeds.supportingcast.fm/123"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://feeds.transistor.fm/private-show"))
        assertTrue(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://alice:s3cr3t@feeds.example.com/rss.xml"))

        assertFalse(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://feeds.npr.org/510289/podcast.xml"))
        assertFalse(PrivateFeedAuthStore.isLikelyPrivateFeedUrl("https://example.com/feed.xml?author=alice"))
        assertFalse(PrivateFeedAuthStore.isLikelyPrivateFeedUrl(""))
    }

    @Test
    fun extractEmbeddedBasicAuth_stripsCredentialsAndDecodesPercentEncoding() {
        val (cleanUrl, cred) = PrivateFeedAuthStore.extractEmbeddedBasicAuth(
            "https://alice%40example.com:p%40ss+1@private.example.com:8443/feed.xml?sort=desc",
        )
        assertEquals("https://private.example.com:8443/feed.xml?sort=desc", cleanUrl)
        assertNotNull(cred)
        assertEquals(FeedAuthType.BASIC, cred?.type)
        assertEquals("alice@example.com", cred?.username)
        assertEquals("p@ss+1", cred?.secret)

        val (unchangedUrl, noCred) = PrivateFeedAuthStore.extractEmbeddedBasicAuth(
            "https://feeds.example.com/public.xml",
        )
        assertEquals("https://feeds.example.com/public.xml", unchangedUrl)
        assertNull(noCred)
    }

    @Test
    fun buildAuthorizationHeader_encodesBasicAndBearerAndHandlesNone() {
        assertNull(
            PrivateFeedAuthStore.buildAuthorizationHeader(
                FeedAuthCredential(type = FeedAuthType.NONE, username = "u", secret = "s"),
            ),
        )
        assertNull(
            PrivateFeedAuthStore.buildAuthorizationHeader(
                FeedAuthCredential(type = FeedAuthType.BASIC, username = "", secret = ""),
            ),
        )
        assertNull(
            PrivateFeedAuthStore.buildAuthorizationHeader(
                FeedAuthCredential(type = FeedAuthType.BEARER, secret = "   "),
            ),
        )

        val basicHeader = PrivateFeedAuthStore.buildAuthorizationHeader(
            FeedAuthCredential(type = FeedAuthType.BASIC, username = "alice", secret = "secret"),
        )
        val expectedBasic = "Basic " + Base64.getEncoder().encodeToString("alice:secret".toByteArray(Charsets.UTF_8))
        assertEquals(expectedBasic, basicHeader)

        val bearerHeader = PrivateFeedAuthStore.buildAuthorizationHeader(
            FeedAuthCredential(type = FeedAuthType.BEARER, secret = "  tok_12345  "),
        )
        assertEquals("Bearer tok_12345", bearerHeader)
    }
}
