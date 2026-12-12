package com.freepodcast.core.security

import java.security.MessageDigest

/**
 * Hardware-accelerated cryptographic digest helpers backed by platform
 * [MessageDigest] (ARMv8 SHA-2 via Conscrypt/BoringSSL on Android).
 */
object CryptoHash {

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7', '8', '9',
        'a', 'b', 'c', 'd', 'e', 'f',
    )

    fun sha256Hex(input: String, maxHexChars: Int = 64): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return toHex(digest, maxHexChars)
    }

    /**
     * Computes the lowercase SHA-1 hex digest required exclusively by the external
     * Podcast Index API v1.0 protocol specification (`Authorization` header).
     *
     * MUST NOT be used for internal integrity checks, keys, or storage identifiers;
     * use [sha256Hex] instead.
     */
    fun podcastIndexLegacyApiV1AuthSha1(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(input.toByteArray(Charsets.UTF_8))
        return toHex(digest, digest.size * 2)
    }

    private fun toHex(bytes: ByteArray, maxHexChars: Int): String {
        val targetChars = maxHexChars.coerceIn(0, bytes.size * 2)
        if (targetChars == 0) return ""
        val out = CharArray(targetChars)
        var outIndex = 0
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            out[outIndex++] = HEX_CHARS[v ushr 4]
            if (outIndex == targetChars) break
            out[outIndex++] = HEX_CHARS[v and 0x0F]
            if (outIndex == targetChars) break
        }
        return String(out)
    }
}
