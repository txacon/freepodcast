package com.freepodcast.core.security

import java.net.URI
import java.util.Locale

/**
 * Pure JVM policy for scoping private-feed Authorization headers strictly by origin and
 * feed directory path prefix (for HTTPS) or exact canonical URL only (for cleartext HTTP) so
 * credentials cannot leak across cleartext transports, mismatched ports, or unrelated tenants
 * on shared hosting origins.
 */
object AuthHeaderScopePolicy {

    data class ScopedAuthEntry(
        val canonicalUrl: String,
        val origin: String,
        val pathPrefix: String,
        val header: String,
        val isHttps: Boolean = true,
    )

    fun normalizeOriginAndPath(rawUrl: String): Triple<Boolean, String, String>? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        val isHttps = when (scheme) {
            "https" -> true
            "http" -> false
            else -> return null
        }

        val host = uri.host?.trim()?.takeIf { it.isNotEmpty() }?.lowercase(Locale.US) ?: return null
        val port = uri.port
        val defaultPort = if (isHttps) 443 else 80
        val hostPart = if (port != -1 && port != defaultPort) "$host:$port" else host
        val origin = "$scheme://$hostPart"
        val path = uri.rawPath.orEmpty().ifBlank { "/" }
        return Triple(isHttps, origin, path)
    }

    fun normalizeHttpsOriginAndPath(rawUrl: String): Pair<String, String>? {
        val (isHttps, origin, path) = normalizeOriginAndPath(rawUrl) ?: return null
        if (!isHttps) return null
        return origin to path
    }

    fun directoryPathPrefix(path: String): String {
        val normalized = if (path.startsWith("/")) path else "/$path"
        val lastSlash = normalized.lastIndexOf('/')
        return if (lastSlash <= 0) "/" else normalized.substring(0, lastSlash + 1)
    }

    fun canonicalUrlKey(rawUrl: String): String? {
        val (_, origin, path) = normalizeOriginAndPath(rawUrl) ?: return null
        return "$origin$path"
    }

    fun canonicalHttpsUrlKey(rawUrl: String): String? {
        val (origin, path) = normalizeHttpsOriginAndPath(rawUrl) ?: return null
        return "$origin$path"
    }

    fun resolveHeaderForUrl(targetUrl: String, entries: List<ScopedAuthEntry>): String? {
        val (isHttps, origin, path) = normalizeOriginAndPath(targetUrl) ?: return null
        val exactKey = "$origin$path"

        // Cleartext HTTP credentials are strictly exact-URL only (no prefix or host fallback,
        // and never satisfied by HTTPS credentials).
        if (!isHttps) {
            return entries.firstOrNull { !it.isHttps && it.canonicalUrl == exactKey }?.header
        }

        val httpsEntries = entries.filter { it.isHttps }
        if (httpsEntries.isEmpty()) return null

        // 1) Exact canonical URL match wins.
        httpsEntries.firstOrNull { it.canonicalUrl == exactKey }?.let { return it.header }

        // 2) Narrow candidates to matching HTTPS origin (scheme + normalized host + port).
        val sameOriginEntries = httpsEntries.filter { it.origin == origin }
        if (sameOriginEntries.isEmpty()) return null

        // 3) Longest non-root directory pathPrefix match wins deterministically if unambiguous.
        val prefixMatches = sameOriginEntries.filter {
            it.pathPrefix != "/" && path.startsWith(it.pathPrefix)
        }
        if (prefixMatches.isNotEmpty()) {
            val maxPrefixLength = prefixMatches.maxOf { it.pathPrefix.length }
            val longestMatches = prefixMatches.filter { it.pathPrefix.length == maxPrefixLength }
            val distinctHeaders = longestMatches.map { it.header }.distinct()
            return if (distinctHeaders.size == 1) distinctHeaders.first() else null
        }

        // 4) Origin-wide fallback ONLY when the entire origin shares a single credential.
        val distinctOriginHeaders = sameOriginEntries.map { it.header }.distinct()
        return if (distinctOriginHeaders.size == 1) distinctOriginHeaders.first() else null
    }

    fun resolveNetworkHopAuthorization(
        hopUrl: String,
        existingAuthHeader: String?,
        hasExternalApiAuthMarker: Boolean,
        entries: List<ScopedAuthEntry>,
    ): String? {
        if (hasExternalApiAuthMarker) return existingAuthHeader
        return resolveHeaderForUrl(hopUrl, entries)
    }
}
