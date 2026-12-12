package com.freepodcast.core.diagnostics

import androidx.media3.common.PlaybackException
import com.freepodcast.core.system.OemBatteryGuard
import com.freepodcast.core.system.OemVendor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class DiagnosticAndErrorMapperTest {

    // ---- DiagnosticLogBuffer.sanitize ----

    @Test
    fun sanitize_redactsPatreonAndSubstackPrivateFeedUrls() {
        val patreonUrl =
            "https://www.patreon.com/rss/MyPrivateShow?auth=AbCdEfGhIjKlMnOpQrStUvWxYz123456&format=rss"
        val patreonSanitized = DiagnosticLogBuffer.sanitize(patreonUrl)
        assertEquals(
            "https://www.patreon.com/[redacted]",
            patreonSanitized,
        )
        assertFalse(patreonSanitized.contains("MyPrivateShow"))
        assertFalse(patreonSanitized.contains("AbCdEfGhIjKlMnOpQrStUvWxYz123456"))

        val substackQueryUrl =
            "https://example.substack.com/feed?token=secretTokenValue99&utm_source=app"
        assertEquals(
            "https://example.substack.com/[redacted]",
            DiagnosticLogBuffer.sanitize(substackQueryUrl),
        )

        val substackPathUrl =
            "https://api.substack.com/feed/podcast/123456/private/a1b2c3d4e5f6g7h8i9j0k1l2m3n4.rss"
        assertEquals(
            "https://api.substack.com/[redacted]",
            DiagnosticLogBuffer.sanitize(substackPathUrl),
        )
    }

    @Test
    fun sanitize_redactsBasicAuthUrlsWithoutCorruptingHostOrTurningIntoEmail() {
        val raw = "Failed to fetch https://alice:superSecretPass@feeds.example.com/private/feed.xml"
        val sanitized = DiagnosticLogBuffer.sanitize(raw)
        assertEquals(
            "Failed to fetch https://feeds.example.com/[redacted]",
            sanitized,
        )
        assertFalse(sanitized.contains("alice"))
        assertFalse(sanitized.contains("superSecretPass"))
        assertFalse(sanitized.contains("feed.xml"))
    }

    @Test
    fun sanitize_redactsHttpUrlPathTokensAndUserInfo() {
        val raw = "Failed syncing https://user:pass@private.example.com/secret_slug_1234/rss?token=xyz"
        val sanitized = DiagnosticLogBuffer.sanitize(raw)

        assertEquals("Failed syncing https://private.example.com/[redacted]", sanitized)
        assertFalse(sanitized.contains("user"))
        assertFalse(sanitized.contains("pass"))
        assertFalse(sanitized.contains("secret_slug_1234"))
        assertFalse(sanitized.contains("xyz"))
    }

    @Test
    fun sanitize_redactsAllSensitiveQueryParamsAndPreservesBenignOnes() {
        val keys = listOf(
            "auth",
            "token",
            "key",
            "secret",
            "pass",
            "password",
            "sig",
            "signature",
            "api_key",
            "apikey",
            "access_token",
            "session",
            "jwt",
        )
        for (key in keys) {
            val url = "podcast://feeds.example.com/rss?page=2&$key=mySecret123&limit=10"
            val sanitized = DiagnosticLogBuffer.sanitize(url)
            assertEquals(
                "podcast://feeds.example.com/rss?page=2&$key=[REDACTED]&limit=10",
                sanitized,
            )
        }
        // Uppercase key names should also be redacted
        assertEquals(
            "podcast://feeds.example.com/rss?API_KEY=[REDACTED]",
            DiagnosticLogBuffer.sanitize("podcast://feeds.example.com/rss?API_KEY=xyz987"),
        )
        // Partial word matches like monkey=1 must NOT be redacted on non-HTTP strings
        assertEquals(
            "podcast://feeds.example.com/rss?monkey=1&author=Jane",
            DiagnosticLogBuffer.sanitize("podcast://feeds.example.com/rss?monkey=1&author=Jane"),
        )
        // HTTP/HTTPS URLs strip query strings and paths entirely down to host
        assertEquals(
            "https://feeds.example.com/[redacted]",
            DiagnosticLogBuffer.sanitize("https://feeds.example.com/rss?monkey=1&author=Jane"),
        )
    }

    @Test
    fun sanitize_redactsAuthorizationBasicAndBearerHeaders() {
        val bearerLog = "Request failed Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc123.sig456 at /feed"
        assertEquals(
            "Request failed Authorization: [REDACTED] at /feed",
            DiagnosticLogBuffer.sanitize(bearerLog),
        )

        val basicLog = "authorization: Basic dXNlcjpwYXNzd29yZA== rejected"
        assertEquals(
            "Authorization: [REDACTED] rejected",
            DiagnosticLogBuffer.sanitize(basicLog),
        )
    }

    @Test
    fun sanitize_redactsLongAlphanumericMixedTokensAndPreservesNormalSlugs() {
        val mixedToken = "AbC123dEf456gHi789jKl012mNo"
        val lettersOnlySlug = "this-is-a-very-long-podcast-episode-slug-without-digits"
        val digitsOnlyId = "123456789012345678901234567890"

        val input = "Media error at $lettersOnlySlug/$digitsOnlyId/$mixedToken/audio.mp3"
        val sanitized = DiagnosticLogBuffer.sanitize(input)

        assertEquals(
            "Media error at $lettersOnlySlug/$digitsOnlyId/[TOKEN]/audio.mp3",
            sanitized,
        )
    }

    @Test
    fun sanitize_redactsEmailsAndLocalPaths() {
        val raw = "Sync error for listener.name+podcast@example.co.uk writing " +
            "/storage/emulated/0/Android/data/com.freepodcast/files/ep123.mp3 and " +
            "/data/user/0/com.freepodcast/cache/freepodcast_diag.log"
        val sanitized = DiagnosticLogBuffer.sanitize(raw)

        assertEquals(
            "Sync error for [EMAIL] writing [LOCAL_PATH] and [LOCAL_PATH]",
            sanitized,
        )
    }

    // ---- DiagnosticLogBuffer.formatReport ----

    @Test
    fun formatReport_formatsMetadataAndSanitizesEventDetails() {
        val events = listOf(
            DiagnosticEvent(
                timestampMs = 1_700_000_000_000L,
                category = "SYNC",
                code = "HTTP_403",
                detail = "Feed https://user:pw@host.com/rss?auth=secret99 failed for a@b.com",
            ),
            DiagnosticEvent(
                timestampMs = 1_700_000_005_000L,
                category = "PLAYBACK",
                code = "IO_TIMEOUT",
                detail = "Path /storage/emulated/0/Music/ep.mp3 timed out",
            ),
        )

        val report = DiagnosticLogBuffer.formatReport(
            appVersion = "1.0 (1)",
            sdkInt = 35,
            manufacturer = "Xiaomi",
            model = "23127PN0CG",
            memoryTier = "HIGH_RAM",
            bufferProfile = "BATTERY_SAVER",
            wifiOnly = true,
            hardwareOffload = true,
            events = events,
        )

        assertTrue(report.contains("AppVersion: 1.0 (1)"))
        assertTrue(report.contains("AndroidSDK: 35"))
        assertTrue(report.contains("Device: Xiaomi 23127PN0CG"))
        assertTrue(report.contains("MemoryTier: HIGH_RAM"))
        assertTrue(report.contains("BufferProfile: BATTERY_SAVER"))
        assertTrue(report.contains("WifiOnly: true"))
        assertTrue(report.contains("HardwareOffload: true"))
        assertTrue(report.contains("Events (2):"))
        assertTrue(report.contains("SYNC/HTTP_403"))
        assertTrue(report.contains("https://host.com/[redacted]"))
        assertTrue(report.contains("[EMAIL]"))
        assertTrue(report.contains("[LOCAL_PATH]"))
        assertFalse(report.contains("user"))
        assertFalse(report.contains("pw"))
        assertFalse(report.contains("secret99"))
        assertFalse(report.contains("a@b.com"))
        assertFalse(report.contains("/storage/emulated/0"))
    }

    @Test
    fun formatReport_handlesEmptyEventsAndBoundsCheck() {
        val report = DiagnosticLogBuffer.formatReport(
            appVersion = "1.0 (1)",
            sdkInt = 26,
            manufacturer = "Google",
            model = "Pixel",
            memoryTier = "LOW_RAM",
            bufferProfile = "LOW_DATA",
            wifiOnly = false,
            hardwareOffload = false,
            events = emptyList(),
        )
        assertTrue(report.contains("Events (0):"))
        assertTrue(report.contains("  (none)"))
        assertEquals(100, DiagnosticLogBuffer.MAX_ENTRIES)
        assertEquals(32 * 1024, DiagnosticLogBuffer.MAX_FILE_BYTES)
    }

    // ---- UserErrorMapper.classifyThrowable & shortDiagnosticCode ----

    @Test
    fun classifyThrowable_mapsNetworkSslStorageAndFeedExceptions() {
        assertEquals(
            UserErrorKind.NO_INTERNET,
            UserErrorMapper.classifyThrowable(UnknownHostException("feeds.example.com")),
        )
        assertEquals(
            UserErrorKind.NO_INTERNET,
            UserErrorMapper.classifyThrowable(ConnectException("Connection refused")),
        )
        assertEquals(
            UserErrorKind.TIMEOUT,
            UserErrorMapper.classifyThrowable(SocketTimeoutException("Read timed out")),
        )
        assertEquals(
            UserErrorKind.SSL_ERROR,
            UserErrorMapper.classifyThrowable(SSLHandshakeException("Chain validation failed")),
        )
        assertEquals(
            UserErrorKind.STREAM_UNAVAILABLE,
            UserErrorMapper.classifyThrowable(EOFException("Unexpected EOF")),
        )
        assertEquals(
            UserErrorKind.INVALID_FEED,
            UserErrorMapper.classifyThrowable(IllegalArgumentException("Malformed feed URL")),
        )
        assertEquals(
            UserErrorKind.STORAGE_FULL,
            UserErrorMapper.classifyThrowable(IOException("write failed: ENOSPC (No space left on device)")),
        )
    }

    @Test
    fun classifyThrowable_mapsRetrofitAndMessageHttpStatusCodesAndCauseChain() {
        assertEquals(
            UserErrorKind.AUTH_REQUIRED,
            UserErrorMapper.classifyThrowable(httpException(401)),
        )
        assertEquals(
            UserErrorKind.AUTH_REQUIRED,
            UserErrorMapper.classifyThrowable(httpException(403)),
        )
        assertEquals(
            UserErrorKind.NOT_FOUND,
            UserErrorMapper.classifyThrowable(httpException(404)),
        )
        assertEquals(
            UserErrorKind.NOT_FOUND,
            UserErrorMapper.classifyThrowable(httpException(410)),
        )
        assertEquals(
            UserErrorKind.SERVER_ERROR,
            UserErrorMapper.classifyThrowable(httpException(429)),
        )
        assertEquals(
            UserErrorKind.SERVER_ERROR,
            UserErrorMapper.classifyThrowable(httpException(503)),
        )

        assertEquals(
            UserErrorKind.AUTH_REQUIRED,
            UserErrorMapper.classifyThrowable(IOException("HTTP status 403 Forbidden")),
        )
        assertEquals(
            UserErrorKind.NOT_FOUND,
            UserErrorMapper.classifyThrowable(IOException("HTTP 404 Not Found")),
        )
        assertEquals(
            UserErrorKind.SERVER_ERROR,
            UserErrorMapper.classifyThrowable(IOException("Server returned HTTP 502")),
        )

        val nested = RuntimeException(
            "Feed refresh failed",
            IOException("Request aborted", SocketTimeoutException("connect timed out")),
        )
        assertEquals(UserErrorKind.TIMEOUT, UserErrorMapper.classifyThrowable(nested))
        assertEquals("IO_TIMEOUT", UserErrorMapper.shortDiagnosticCode(nested))
    }

    @Test
    fun shortDiagnosticCode_neverLeaksRawUrlsOrSecrets() {
        val secretUrl = "https://alice:secret@private.example.com/feed?auth=topsecret123"
        val err = RuntimeException("Failed for $secretUrl", UnknownHostException(secretUrl))
        val code = UserErrorMapper.shortDiagnosticCode(err)

        assertEquals("UNKNOWN_HOST", code)
        assertFalse(code.contains("private.example.com"))
        assertFalse(code.contains("topsecret123"))

        assertEquals("HTTP_403", UserErrorMapper.shortDiagnosticCode(httpException(403)))
        assertEquals("STORAGE_FULL", UserErrorMapper.shortDiagnosticCode(IOException("ENOSPC")))
        assertEquals("SSL_ERROR", UserErrorMapper.shortDiagnosticCode(SSLHandshakeException("bad cert")))
    }

    // ---- UserErrorMapper.classifyPlaybackError ----

    @Test
    fun classifyPlaybackError_mapsMedia3ErrorCodes() {
        assertEquals(
            UserErrorKind.NO_INTERNET,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED),
        )
        assertEquals(
            UserErrorKind.TIMEOUT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT),
        )
        assertEquals(
            UserErrorKind.STREAM_UNAVAILABLE,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS),
        )
        assertEquals(
            UserErrorKind.NOT_FOUND,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND),
        )
        assertEquals(
            UserErrorKind.AUTH_REQUIRED,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_IO_NO_PERMISSION),
        )
        assertEquals(
            UserErrorKind.UNSUPPORTED_FORMAT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED),
        )
        assertEquals(
            UserErrorKind.UNSUPPORTED_FORMAT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED),
        )
        assertEquals(
            UserErrorKind.UNSUPPORTED_FORMAT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED),
        )
        assertEquals(
            UserErrorKind.UNSUPPORTED_FORMAT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED),
        )
        assertEquals(
            UserErrorKind.UNSUPPORTED_FORMAT,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED),
        )
        assertEquals(
            UserErrorKind.UNKNOWN,
            UserErrorMapper.classifyPlaybackError(PlaybackException.ERROR_CODE_UNSPECIFIED),
        )
    }

    // ---- OemBatteryGuard.detectVendor & shouldWarn ----

    @Test
    fun detectVendor_identifiesAllSupportedOemBrandsCaseInsensitively() {
        assertEquals(OemVendor.HONOR_HUAWEI, OemBatteryGuard.detectVendor("HUAWEI", "HONOR"))
        assertEquals(OemVendor.HONOR_HUAWEI, OemBatteryGuard.detectVendor("Honor", "honor"))
        assertEquals(OemVendor.XIAOMI, OemBatteryGuard.detectVendor("Xiaomi", "Redmi"))
        assertEquals(OemVendor.XIAOMI, OemBatteryGuard.detectVendor("Xiaomi", "POCO"))
        assertEquals(OemVendor.SAMSUNG, OemBatteryGuard.detectVendor("samsung", "samsung"))
        assertEquals(OemVendor.OPPO_REALME_ONEPLUS, OemBatteryGuard.detectVendor("OPPO", "OPPO"))
        assertEquals(OemVendor.OPPO_REALME_ONEPLUS, OemBatteryGuard.detectVendor("realme", "realme"))
        assertEquals(OemVendor.OPPO_REALME_ONEPLUS, OemBatteryGuard.detectVendor("OnePlus", "OnePlus"))
        assertEquals(OemVendor.VIVO, OemBatteryGuard.detectVendor("vivo", "vivo"))
        assertEquals(OemVendor.VIVO, OemBatteryGuard.detectVendor("vivo", "iQOO"))
        assertEquals(OemVendor.OTHER, OemBatteryGuard.detectVendor("Google", "google"))
        assertEquals(OemVendor.OTHER, OemBatteryGuard.detectVendor("motorola", "motorola"))
    }

    @Test
    fun shouldWarn_respectsBackgroundRestrictionAndOemExemption() {
        assertTrue(
            OemBatteryGuard.shouldWarn(
                vendor = OemVendor.OTHER,
                isBackgroundRestricted = true,
                isIgnoringBatteryOptimizations = true,
            ),
        )
        assertFalse(
            OemBatteryGuard.shouldWarn(
                vendor = OemVendor.OTHER,
                isBackgroundRestricted = false,
                isIgnoringBatteryOptimizations = false,
            ),
        )
        assertTrue(
            OemBatteryGuard.shouldWarn(
                vendor = OemVendor.XIAOMI,
                isBackgroundRestricted = false,
                isIgnoringBatteryOptimizations = false,
            ),
        )
        assertFalse(
            OemBatteryGuard.shouldWarn(
                vendor = OemVendor.XIAOMI,
                isBackgroundRestricted = false,
                isIgnoringBatteryOptimizations = true,
            ),
        )
    }

    private fun httpException(code: Int): HttpException {
        val body = """{"error":"status $code"}""".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<String>(code, body))
    }
}
