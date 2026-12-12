package com.freepodcast.core.util

import java.net.URI
import java.util.Locale

/**
 * Pure JVM helper for normalizing podcast deep-link URIs (`podcast:`, `pcast:`, `itpc:`, `feed:`)
 * into clean `http://` or `https://` feed URLs.
 */
object DeepLinkParser {

    private val SCHEME_PREFIX_REGEX = Regex("^(?i)(?:podcast|pcast|itpc|feed):(?://)?")

    fun normalizeFeedDeepLink(rawUri: String?): String? {
        val trimmed = rawUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = SCHEME_PREFIX_REGEX.find(trimmed) ?: return null
        val rawRemainder = trimmed.substring(match.value.length).trim()
        if (rawRemainder.isEmpty()) return null
        if (match.value.endsWith("//") && rawRemainder.startsWith("/")) return null
        val remainder = if (rawRemainder.startsWith("/")) {
            val stripped = rawRemainder.removePrefix("/")
            if (stripped.startsWith("/")) return null
            stripped
        } else {
            rawRemainder
        }
        if (remainder.isEmpty()) return null

        val normalized = when {
            remainder.startsWith("https:", ignoreCase = true) -> {
                val afterColon = remainder.substring(6)
                val rest = stripAtMostTwoSlashes(afterColon) ?: return null
                "https://$rest"
            }
            remainder.startsWith("http:", ignoreCase = true) -> {
                val afterColon = remainder.substring(5)
                val rest = stripAtMostTwoSlashes(afterColon) ?: return null
                "http://$rest"
            }
            else -> "https://$remainder"
        }

        val parsed = runCatching { URI(normalized) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return null
        if (parsed.userInfo != null) return null
        if (parsed.port != -1 && parsed.port !in 1..65535) return null

        val host = parsed.host?.trim() ?: return null
        if (host.isEmpty() || !host.contains('.') || host.startsWith('.') || host.endsWith('.') || host.contains("..")) {
            return null
        }
        if (isPrivateOrLocalHost(host)) return null

        return normalized
    }

    private fun stripAtMostTwoSlashes(afterColon: String): String? {
        val rest = when {
            afterColon.startsWith("///") -> return null
            afterColon.startsWith("//") -> afterColon.substring(2)
            afterColon.startsWith("/") -> afterColon.substring(1)
            else -> afterColon
        }
        return rest.takeIf { it.isNotEmpty() && !it.startsWith("/") }
    }

    internal fun isPrivateOrLocalHost(host: String): Boolean {
        val normalized = host.trim().lowercase(Locale.US).trimEnd('.')
        if (normalized.isEmpty()) return true
        if (
            normalized == "localhost" ||
            normalized.endsWith(".localhost") ||
            normalized.endsWith(".local")
        ) {
            return true
        }
        if (normalized.startsWith("[") || normalized.contains(':')) {
            return true
        }

        val octets = parseIpv4Octets(normalized) ?: return false
        val first = octets[0]
        val second = octets[1]
        return when {
            first == 0 -> true
            first == 10 -> true
            first == 127 -> true
            first == 100 && second in 64..127 -> true
            first == 169 && second == 254 -> true
            first == 172 && second in 16..31 -> true
            first == 192 && second == 168 -> true
            else -> false
        }
    }

    private fun parseIpv4Octets(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val octets = IntArray(4)
        for (i in 0 until 4) {
            val part = parts[i]
            if (part.isEmpty() || part.any { !it.isDigit() }) return null
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
            octets[i] = value
        }
        return octets
    }
}
