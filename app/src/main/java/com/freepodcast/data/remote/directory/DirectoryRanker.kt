package com.freepodcast.data.remote.directory

import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioStationResult
import java.text.Normalizer

data class RankedPodcastCandidate(
    val item: PodcastSearchResult,
    val providerRank: Int,
)

data class RankedRadioCandidate(
    val item: RadioStationResult,
    val providerRank: Int,
)

/**
 * Pure Kotlin deduplication, metadata-merging, and deterministic ranking engine for
 * aggregated podcast and radio directory results.
 */
object DirectoryRanker {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TRACKING_PARAM_NAMES = setOf("ref", "source", "format")
    private val PREFERRED_RADIO_CODECS = setOf("AAC", "AAC+", "OPUS", "OGG")

    fun canonicalUrlKey(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""

        val noFragment = trimmed.substringBefore('#')
        val qIndex = noFragment.indexOf('?')
        val rawPath = if (qIndex >= 0) noFragment.substring(0, qIndex) else noFragment
        val rawQuery = if (qIndex >= 0) noFragment.substring(qIndex + 1) else ""

        val cleanBase = rawPath
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')

        if (cleanBase.isEmpty()) return ""
        if (rawQuery.isBlank()) return cleanBase

        val keptParams = rawQuery
            .split('&')
            .filter { param ->
                if (param.isBlank()) return@filter false
                val key = param.substringBefore('=').lowercase()
                !key.startsWith("utm_") && key !in TRACKING_PARAM_NAMES
            }

        return if (keptParams.isEmpty()) {
            cleanBase
        } else {
            "$cleanBase?${keptParams.joinToString("&")}"
        }
    }

    fun canonicalTextKey(raw: String): String {
        if (raw.isBlank()) return ""
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val stripped = DIACRITICS_REGEX.replace(decomposed, "").lowercase()
        val cleaned = buildString(stripped.length) {
            for (ch in stripped) {
                when {
                    ch.isLetterOrDigit() -> append(ch)
                    ch.isWhitespace() -> append(' ')
                    else -> append(' ')
                }
            }
        }
        return WHITESPACE_REGEX.replace(cleaned.trim(), " ")
    }

    fun mergeAndRankPodcasts(
        candidates: List<RankedPodcastCandidate>,
        query: String = "",
        limit: Int = 40,
    ): List<PodcastSearchResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val groups = ArrayList<MutablePodcastGroup>(candidates.size)
        val byPrimaryKey = HashMap<String, MutablePodcastGroup>(candidates.size)
        val bySecondaryKey = HashMap<String, MutablePodcastGroup>(candidates.size)

        for (candidate in candidates) {
            val item = candidate.item
            if (item.title.isBlank()) continue
            val primaryKey = canonicalUrlKey(item.feedUrl)
            if (primaryKey.isEmpty()) continue

            val normTitle = canonicalTextKey(item.title)
            val normSubtitle = canonicalTextKey(item.subtitle)
            val secondaryKey = if (normSubtitle.isNotBlank() || normTitle.length >= 8) {
                "$normTitle|$normSubtitle"
            } else {
                null
            }

            val existing = byPrimaryKey[primaryKey] ?: secondaryKey?.let { bySecondaryKey[it] }
            if (existing == null) {
                val group = MutablePodcastGroup(
                    bestItem = item,
                    bestQuality = podcastBaseQuality(item),
                    bestRank = candidate.providerRank,
                    providers = linkedSetOf(item.provider),
                )
                groups.add(group)
                byPrimaryKey[primaryKey] = group
                if (secondaryKey != null) {
                    bySecondaryKey[secondaryKey] = group
                }
            } else {
                existing.merge(candidate)
                byPrimaryKey.putIfAbsent(primaryKey, existing)
                if (secondaryKey != null) {
                    bySecondaryKey.putIfAbsent(secondaryKey, existing)
                }
            }
        }

        val normQuery = canonicalTextKey(query)
        val wholeWordRegex = if (normQuery.isNotBlank()) {
            Regex("(^|\\s)${Regex.escape(normQuery)}(\\s|$)")
        } else {
            null
        }

        return groups
            .map { group ->
                val score = scorePodcastGroup(group, normQuery, wholeWordRegex)
                ScoredPodcast(item = group.bestItem, score = score, bestRank = group.bestRank)
            }
            .sortedWith(
                compareByDescending<ScoredPodcast> { it.score }
                    .thenBy { it.bestRank }
                    .thenBy { it.item.title.lowercase() },
            )
            .take(limit)
            .map { it.item }
    }

    fun mergeAndRankRadios(
        candidates: List<RankedRadioCandidate>,
        query: String = "",
        deviceCountryCode: String = "",
        limit: Int = 40,
    ): List<RadioStationResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val groups = ArrayList<MutableRadioGroup>(candidates.size)
        val byPrimaryKey = HashMap<String, MutableRadioGroup>(candidates.size)
        val bySecondaryKey = HashMap<String, MutableRadioGroup>(candidates.size)

        for (candidate in candidates) {
            val item = candidate.item
            if (item.title.isBlank()) continue
            val primaryKey = canonicalUrlKey(item.streamUrl)
            if (primaryKey.isEmpty()) continue

            val normTitle = canonicalTextKey(item.title)
            val secondaryKey = if (normTitle.isNotBlank()) {
                "$normTitle|${item.countryCode.trim().uppercase()}"
            } else {
                null
            }

            val existing = byPrimaryKey[primaryKey] ?: secondaryKey?.let { bySecondaryKey[it] }
            if (existing == null) {
                val group = MutableRadioGroup(
                    bestItem = item,
                    bestQuality = radioBaseQuality(item),
                    bestRank = candidate.providerRank,
                    providers = linkedSetOf(item.provider),
                )
                groups.add(group)
                byPrimaryKey[primaryKey] = group
                if (secondaryKey != null) {
                    bySecondaryKey[secondaryKey] = group
                }
            } else {
                existing.merge(candidate)
                byPrimaryKey.putIfAbsent(primaryKey, existing)
                if (secondaryKey != null) {
                    bySecondaryKey.putIfAbsent(secondaryKey, existing)
                }
            }
        }

        val normQuery = canonicalTextKey(query)
        val trimmedCountry = deviceCountryCode.trim()

        return groups
            .map { group ->
                val score = scoreRadioGroup(group, normQuery, trimmedCountry)
                ScoredRadio(item = group.bestItem, score = score, bestRank = group.bestRank)
            }
            .sortedWith(
                compareByDescending<ScoredRadio> { it.score }
                    .thenBy { it.bestRank }
                    .thenBy { it.item.title.lowercase() },
            )
            .take(limit)
            .map { it.item }
    }

    private fun scorePodcastGroup(
        group: MutablePodcastGroup,
        normQuery: String,
        wholeWordRegex: Regex?,
    ): Double {
        val item = group.bestItem
        var score = 0.0

        if (normQuery.isNotBlank()) {
            val normTitle = canonicalTextKey(item.title)
            val normSub = canonicalTextKey(item.subtitle)
            score += when {
                normTitle == normQuery -> 40.0
                normTitle.startsWith(normQuery) -> 28.0
                wholeWordRegex != null && wholeWordRegex.containsMatchIn(normTitle) -> 20.0
                normTitle.contains(normQuery) -> 12.0
                else -> 0.0
            }
            if (normSub.contains(normQuery)) {
                score += 10.0
            }
        }

        val providerWeight = group.providers.maxOfOrNull(::podcastProviderWeight) ?: 8.0
        score += providerWeight
        score += 12.0 * (group.providers.size - 1)

        if (!item.artworkUrl.isNullOrBlank()) score += 6.0
        if (item.feedUrl.startsWith("https://", ignoreCase = true)) score += 4.0
        if (item.subtitle.isNotBlank()) score += 3.0

        score += (15 - group.bestRank).coerceAtLeast(0) * 0.5
        return score
    }

    private fun scoreRadioGroup(
        group: MutableRadioGroup,
        normQuery: String,
        deviceCountryCode: String,
    ): Double {
        val item = group.bestItem
        var score = 0.0

        if (normQuery.isNotBlank()) {
            val normTitle = canonicalTextKey(item.title)
            val normSub = canonicalTextKey(item.subtitle)
            score += when {
                normTitle == normQuery -> 35.0
                normTitle.startsWith(normQuery) -> 22.0
                normTitle.contains(normQuery) -> 12.0
                else -> 0.0
            }
            if (normSub.contains(normQuery)) {
                score += 6.0
            }
        }

        val providerWeight = group.providers.maxOfOrNull(::radioProviderWeight) ?: 8.0
        score += providerWeight

        if (item.streamUrl.startsWith("https://", ignoreCase = true)) score += 6.0
        score += when {
            item.bitrateKbps >= 128 -> 5.0
            item.bitrateKbps >= 64 -> 3.0
            else -> 0.0
        }
        if (item.codec.trim().uppercase() in PREFERRED_RADIO_CODECS) score += 4.0
        if (!item.artworkUrl.isNullOrBlank()) score += 3.0

        if (deviceCountryCode.isNotBlank() &&
            item.countryCode.equals(deviceCountryCode, ignoreCase = true)
        ) {
            score += 8.0
        }

        score += 10.0 * (group.providers.size - 1)
        score += (15 - group.bestRank).coerceAtLeast(0) * 0.4
        return score
    }

    private fun podcastProviderWeight(provider: DirectoryProvider): Double = when (provider) {
        DirectoryProvider.PODCAST_INDEX -> 18.0
        DirectoryProvider.APPLE_CHARTS -> 16.0
        DirectoryProvider.ITUNES -> 16.0
        DirectoryProvider.FYYD -> 14.0
        DirectoryProvider.GPODDER -> 10.0
        else -> 8.0
    }

    private fun radioProviderWeight(provider: DirectoryProvider): Double = when (provider) {
        DirectoryProvider.RADIO_BROWSER -> 18.0
        DirectoryProvider.SOMAFM -> 17.0
        DirectoryProvider.RADIO_GARDEN -> 12.0
        else -> 8.0
    }

    private fun podcastBaseQuality(item: PodcastSearchResult): Double {
        var quality = podcastProviderWeight(item.provider)
        if (!item.artworkUrl.isNullOrBlank()) {
            quality += if (isLowResArtwork(item.artworkUrl)) 4.0 else 6.0
        }
        if (item.feedUrl.startsWith("https://", ignoreCase = true)) quality += 4.0
        if (item.subtitle.isNotBlank()) quality += 3.0
        return quality
    }

    private fun radioBaseQuality(item: RadioStationResult): Double {
        var quality = radioProviderWeight(item.provider)
        if (item.streamUrl.startsWith("https://", ignoreCase = true)) quality += 4.0
        if (item.bitrateKbps >= 128) quality += 4.0 else if (item.bitrateKbps >= 64) quality += 2.0
        if (item.codec.trim().uppercase() in PREFERRED_RADIO_CODECS) quality += 3.0
        if (!item.artworkUrl.isNullOrBlank()) quality += 2.0
        return quality
    }

    private fun isLowResArtwork(url: String): Boolean {
        return url.contains("100x100", ignoreCase = true) ||
            url.contains("scaled_logo", ignoreCase = true)
    }

    private fun pickBetterArtwork(primary: String?, secondary: String?): String? {
        val first = primary?.takeIf { it.isNotBlank() }
        val second = secondary?.takeIf { it.isNotBlank() }
        if (first == null) return second
        if (second == null) return first
        return if (isLowResArtwork(first) && !isLowResArtwork(second)) second else first
    }

    private class MutablePodcastGroup(
        var bestItem: PodcastSearchResult,
        var bestQuality: Double,
        var bestRank: Int,
        val providers: MutableSet<DirectoryProvider>,
    ) {
        fun merge(candidate: RankedPodcastCandidate) {
            providers.add(candidate.item.provider)
            bestRank = minOf(bestRank, candidate.providerRank)

            val candidateQuality = podcastBaseQuality(candidate.item)
            val (primary, secondary) = if (candidateQuality > bestQuality) {
                bestQuality = candidateQuality
                candidate.item to bestItem
            } else {
                bestItem to candidate.item
            }

            val mergedArtwork = pickBetterArtwork(primary.artworkUrl, secondary.artworkUrl)
            val mergedSubtitle = primary.subtitle.ifBlank { secondary.subtitle }
            val mergedFeedUrl = if (!primary.feedUrl.startsWith("https://", ignoreCase = true) &&
                secondary.feedUrl.startsWith("https://", ignoreCase = true)
            ) {
                secondary.feedUrl
            } else {
                primary.feedUrl
            }

            bestItem = primary.copy(
                subtitle = mergedSubtitle,
                artworkUrl = mergedArtwork,
                feedUrl = mergedFeedUrl,
            )
        }
    }

    private class MutableRadioGroup(
        var bestItem: RadioStationResult,
        var bestQuality: Double,
        var bestRank: Int,
        val providers: MutableSet<DirectoryProvider>,
    ) {
        fun merge(candidate: RankedRadioCandidate) {
            providers.add(candidate.item.provider)
            bestRank = minOf(bestRank, candidate.providerRank)

            val candidateQuality = radioBaseQuality(candidate.item)
            val (primary, secondary) = if (candidateQuality > bestQuality) {
                bestQuality = candidateQuality
                candidate.item to bestItem
            } else {
                bestItem to candidate.item
            }

            bestItem = primary.copy(
                subtitle = primary.subtitle.ifBlank { secondary.subtitle },
                artworkUrl = pickBetterArtwork(primary.artworkUrl, secondary.artworkUrl),
                codec = primary.codec.ifBlank { secondary.codec },
                bitrateKbps = if (primary.bitrateKbps > 0) primary.bitrateKbps else secondary.bitrateKbps,
                countryCode = primary.countryCode.ifBlank { secondary.countryCode },
            )
        }
    }

    private data class ScoredPodcast(
        val item: PodcastSearchResult,
        val score: Double,
        val bestRank: Int,
    )

    private data class ScoredRadio(
        val item: RadioStationResult,
        val score: Double,
        val bestRank: Int,
    )
}
