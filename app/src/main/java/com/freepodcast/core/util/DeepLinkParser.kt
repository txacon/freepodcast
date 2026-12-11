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
        val remainder = trimmed.substring(match.value.length).trim().trimStart('/')
        if (remainder.isEmpty()) return null

        val normalized = when {
            remainder.startsWith("https:", ignoreCase = true) -> {
                val rest = remainder.substring(6).trimStart('/')
                if (rest.isEmpty()) return null
                "https://$rest"
            }
            remainder.startsWith("http:", ignoreCase = true) -> {
                val rest = remainder.substring(5).trimStart('/')
                if (rest.isEmpty()) return null
                "http://$rest"
            }
            else -> "https://$remainder"
        }

        val parsed = runCatching { URI(normalized) }.getOrNull() ?: return null
        val scheme = parsed.scheme?.lowercase(Locale.US)
        if (scheme != "http" && scheme != "https") return null

        val host = parsed.host?.trim() ?: return null
        if (host.isEmpty() || !host.contains('.') || host.startsWith('.') || host.endsWith('.') || host.contains("..")) {
            return null
        }

        return normalized
    }
}
