package com.freepodcast.data.remote.directory

import java.net.InetAddress
import java.util.Locale
import kotlin.math.abs

/**
 * Pure JVM-testable helper for dynamic Radio-Browser API mirror discovery via DNS
 * with deterministic normalization and resilient fallback mirrors.
 */
object RadioBrowserServerDiscovery {

    const val DISCOVERY_HOST = "all.api.radio-browser.info"
    private const val MIRROR_SUFFIX = ".api.radio-browser.info"
    private val IPV4_LITERAL_REGEX = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")
    private val HOSTNAME_LABEL_REGEX = Regex("^[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$")

    val FALLBACK_MIRRORS: List<String> = listOf(
        "https://de1.api.radio-browser.info/",
        "https://fi1.api.radio-browser.info/",
        "https://at1.api.radio-browser.info/",
        "https://nl1.api.radio-browser.info/",
    )

    /**
     * Filters and normalizes discovered DNS hostnames to canonical `https://<host>/` base URLs,
     * preserving order, deduplicating, and appending any missing [fallbackMirrors].
     */
    fun normalizeDiscoveredHosts(
        hostNames: Iterable<String>,
        fallbackMirrors: List<String> = FALLBACK_MIRRORS,
    ): List<String> {
        val result = LinkedHashSet<String>()
        for (raw in hostNames) {
            val host = raw.trim().trimEnd('.').lowercase(Locale.ROOT)
            if (!isValidMirrorHost(host)) continue
            result.add("https://$host/")
        }
        for (fallback in fallbackMirrors) {
            val normalized = normalizeBaseUrl(fallback)
            if (normalized != null) {
                result.add(normalized)
            }
        }
        return result.toList()
    }

    /**
     * Resolves active Radio-Browser mirrors from DNS for [DISCOVERY_HOST], falling back to
     * [FALLBACK_MIRRORS] whenever DNS fails or returns no valid mirror hosts.
     */
    fun discoverMirrorsFromDns(): List<String> {
        val discovered = runCatching {
            InetAddress.getAllByName(DISCOVERY_HOST).mapNotNull { it.canonicalHostName }
        }.getOrElse { emptyList() }
        return normalizeDiscoveredHosts(discovered)
    }

    private fun isValidMirrorHost(host: String): Boolean {
        if (host.isBlank() || host == DISCOVERY_HOST) return false
        if (':' in host || '/' in host || host.any(Char::isWhitespace)) return false
        if (IPV4_LITERAL_REGEX.matches(host)) return false
        if (!host.endsWith(MIRROR_SUFFIX)) return false
        val prefix = host.removeSuffix(MIRROR_SUFFIX)
        if (prefix.isEmpty()) return false
        return prefix.split('.').all { label -> HOSTNAME_LABEL_REGEX.matches(label) }
    }

    private fun normalizeBaseUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        return if (trimmed.endsWith("/")) trimmed else "$trimmed/"
    }
}

/**
 * Pure JVM-testable stream resolver for SomaFM channels using `channels.json` playlist metadata
 * and deterministic multi-host Icecast pool rotation.
 */
object SomaFmStreamResolver {

    val FALLBACK_ICE_HOSTS: List<String> = listOf(
        "ice1.somafm.com",
        "ice2.somafm.com",
        "ice4.somafm.com",
        "ice6.somafm.com",
    )

    private val PLS_FILE_LINE_REGEX = Regex("^\\s*File\\d+\\s*=\\s*(.+?)\\s*$", RegexOption.IGNORE_CASE)
    private val URL_BITRATE_REGEX = Regex("-(\\d{2,3})(?:-|\\.)")

    data class ResolvedSomaStream(
        val streamUrl: String,
        val codec: String,
        val bitrateKbps: Int,
    )

    /**
     * Resolves the best stream URL, codec, and bitrate for a SomaFM channel from its
     * [playlists] metadata, preferring direct audio URLs over playlist pointers and rotating
     * across [FALLBACK_ICE_HOSTS] deterministically when synthesizing a stream URL.
     */
    fun resolveFromChannel(
        channelId: String,
        playlists: List<SomaFmPlaylistDto>,
        hostIndex: Int = 0,
    ): ResolvedSomaStream? {
        val cleanId = channelId.trim()
        if (cleanId.isEmpty()) return null

        val directCandidate = playlists
            .asSequence()
            .filter { isDirectAudioUrl(it.url) }
            .maxWithOrNull(
                compareBy<SomaFmPlaylistDto> { isAacPlaylist(it) }
                    .thenBy { qualityRank(it.quality) }
                    .thenBy { it.url.trim().startsWith("https://", ignoreCase = true) },
            )

        if (directCandidate != null) {
            val cleanUrl = directCandidate.url.trim()
            val codec = if (isAacPlaylist(directCandidate)) "AAC" else "MP3"
            val bitrate = inferBitrateKbps(
                quality = directCandidate.quality,
                url = cleanUrl,
            )
            return ResolvedSomaStream(
                streamUrl = cleanUrl,
                codec = codec,
                bitrateKbps = bitrate,
            )
        }

        val preferAac = playlists.isEmpty() || playlists.any(::isAacPlaylist)
        val codec = if (preferAac) "AAC" else "MP3"
        val matchingPlaylists = playlists.filter { isAacPlaylist(it) == preferAac }
        val bestQuality = matchingPlaylists
            .maxByOrNull { qualityRank(it.quality) }
            ?.quality
            .orEmpty()
        val bitrate = if (matchingPlaylists.isEmpty()) {
            128
        } else {
            inferBitrateKbps(
                quality = bestQuality,
                url = matchingPlaylists.maxByOrNull { qualityRank(it.quality) }?.url.orEmpty(),
            )
        }

        val safeOffset = hostIndex.coerceAtLeast(0).toLong()
        val deterministicIndex = ((abs(cleanId.hashCode().toLong()) + safeOffset) % FALLBACK_ICE_HOSTS.size).toInt()
        val host = FALLBACK_ICE_HOSTS[deterministicIndex]
        val suffix = if (codec == "AAC") "aac" else "mp3"

        return ResolvedSomaStream(
            streamUrl = "https://$host/$cleanId-$bitrate-$suffix",
            codec = codec,
            bitrateKbps = bitrate,
        )
    }

    /**
     * Parses the first valid `http://` or `https://` stream URL (`File1=...`) from an Icecast/Shoutcast `.pls` file.
     */
    fun parseFirstStreamFromPls(plsContent: String): String? {
        if (plsContent.isBlank()) return null
        for (line in plsContent.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
            val match = PLS_FILE_LINE_REGEX.matchEntire(trimmed) ?: continue
            val candidateUrl = match.groupValues[1].trim()
            if (isHttpStreamUrl(candidateUrl)) {
                return candidateUrl
            }
        }
        return null
    }

    private fun isHttpStreamUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("https://") -> trimmed.length > "https://".length
            lower.startsWith("http://") -> trimmed.length > "http://".length
            else -> false
        }
    }

    private fun isDirectAudioUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!isHttpStreamUrl(trimmed)) return false
        val pathOnly = trimmed
            .substringBefore('?')
            .substringBefore('#')
            .lowercase(Locale.ROOT)
        return !pathOnly.endsWith(".pls") &&
            !pathOnly.endsWith(".m3u") &&
            !pathOnly.endsWith(".m3u8")
    }

    private fun isAacPlaylist(playlist: SomaFmPlaylistDto): Boolean {
        val format = playlist.format.trim().lowercase(Locale.ROOT)
        if (format.contains("aac")) return true
        if (format.contains("mp3")) return false
        val urlLower = playlist.url.trim().lowercase(Locale.ROOT)
        return urlLower.contains("aac")
    }

    private fun qualityRank(quality: String): Int = when (quality.trim().lowercase(Locale.ROOT)) {
        "highest" -> 4
        "high" -> 3
        "medium" -> 2
        "low" -> 1
        else -> 2
    }

    private fun inferBitrateKbps(quality: String, url: String): Int {
        val explicitFromUrl = URL_BITRATE_REGEX.find(url.lowercase(Locale.ROOT))
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        if (explicitFromUrl != null && explicitFromUrl > 0) {
            return explicitFromUrl
        }
        return when (quality.trim().lowercase(Locale.ROOT)) {
            "low" -> 64
            "highest", "high" -> 128
            else -> 128
        }
    }
}
