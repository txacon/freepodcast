package com.freepodcast.data.remote.directory

import com.freepodcast.data.remote.rss.ParsedEpisode
import com.freepodcast.data.remote.rss.ParsedFeed
import com.freepodcast.domain.model.AudiobookSearchResult
import com.freepodcast.domain.model.DirectoryProvider
import com.freepodcast.domain.model.PodcastSearchResult
import com.freepodcast.domain.model.RadioAudioQuality
import com.freepodcast.domain.model.RadioQualityTier
import com.freepodcast.domain.model.RadioStationResult
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

data class RankedPodcastCandidate(
    val item: PodcastSearchResult,
    val providerRank: Int,
)

data class RankedRadioCandidate(
    val item: RadioStationResult,
    val providerRank: Int,
)

data class RankedAudiobookCandidate(
    val item: AudiobookSearchResult,
    val providerRank: Int,
)

/**
 * Pure Kotlin deduplication, metadata-merging, and deterministic ranking engine for
 * aggregated podcast and radio directory results.
 */
object DirectoryRanker {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TRACK_LEADING_DIGITS_REGEX = Regex("^(\\d+)")
    private val TRACKING_PARAM_NAMES = setOf("ref", "source", "format")
    private val LANGUAGE_ALIASES: Map<String, Set<String>> = mapOf(
        "es" to setOf("es", "spa", "spanish", "espanol", "castellano", "castilian"),
        "en" to setOf("en", "eng", "english", "ingles"),
        "fr" to setOf("fr", "fre", "fra", "french", "francais"),
        "de" to setOf("de", "ger", "deu", "german", "deutsch", "aleman"),
        "it" to setOf("it", "ita", "italian", "italiano"),
        "pt" to setOf("pt", "por", "portuguese", "portugues"),
        "pl" to setOf("pl", "pol", "polish", "polski"),
        "tr" to setOf("tr", "tur", "turkish", "turkce"),
        "id" to setOf("id", "ind", "indonesian", "bahasa"),
        "hi" to setOf("hi", "hin", "hindi"),
        "ja" to setOf("ja", "jpn", "japanese"),
        "ar" to setOf("ar", "ara", "arabic"),
        "ru" to setOf("ru", "rus", "russian"),
        "zh" to setOf("zh", "chi", "zho", "chinese"),
        "nl" to setOf("nl", "dut", "nld", "dutch", "nederlands"),
    )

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
        preferredLanguages: Set<String> = emptySet(),
    ): List<PodcastSearchResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val groups = ArrayList<MutablePodcastGroup>(candidates.size)
        val byPrimaryKey = HashMap<String, MutablePodcastGroup>(candidates.size)
        val bySecondaryKey = HashMap<String, MutablePodcastGroup>(candidates.size)

        for (candidate in candidates) {
            val item = candidate.item
            if (item.title.isBlank()) continue
            if (preferredLanguages.isNotEmpty() &&
                !ContentLanguageFilter.matchesContentLanguages(
                    declaredLanguage = item.language,
                    title = item.title,
                    allowedCodes = preferredLanguages,
                )
            ) {
                continue
            }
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
                val score = scorePodcastGroup(group, normQuery, wholeWordRegex, preferredLanguages)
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
        preferredLanguages: Set<String> = emptySet(),
        strictLanguageFilter: Boolean = true,
    ): List<RadioStationResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val groups = ArrayList<MutableRadioGroup>(candidates.size)
        val byPrimaryKey = HashMap<String, MutableRadioGroup>(candidates.size)
        val bySecondaryKey = HashMap<String, MutableRadioGroup>(candidates.size)

        for (candidate in candidates) {
            val item = candidate.item
            if (item.title.isBlank()) continue
            if (strictLanguageFilter &&
                preferredLanguages.isNotEmpty() &&
                !ContentLanguageFilter.matchesContentLanguages(
                    declaredLanguage = item.language,
                    title = item.title,
                    allowedCodes = preferredLanguages,
                )
            ) {
                continue
            }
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
                val score = scoreRadioGroup(
                    group = group,
                    normQuery = normQuery,
                    deviceCountryCode = trimmedCountry,
                    preferredLanguages = preferredLanguages,
                    strictLanguageFilter = strictLanguageFilter,
                )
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

    fun mergeAndRankAudiobooks(
        candidates: List<RankedAudiobookCandidate>,
        query: String = "",
        deviceLanguage: String = "",
        limit: Int = 30,
        preferredLanguages: Set<String> = emptySet(),
    ): List<AudiobookSearchResult> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val groups = ArrayList<MutableAudiobookGroup>(candidates.size)
        val byFeedKey = HashMap<String, MutableAudiobookGroup>(candidates.size)
        val byArchiveKey = HashMap<String, MutableAudiobookGroup>(candidates.size)
        val byTitleAuthorKey = HashMap<String, MutableAudiobookGroup>(candidates.size)

        for (candidate in candidates) {
            val item = candidate.item
            if (item.title.isBlank()) continue
            if (preferredLanguages.isNotEmpty() &&
                !ContentLanguageFilter.matchesContentLanguages(
                    declaredLanguage = item.language,
                    title = item.title,
                    allowedCodes = preferredLanguages,
                )
            ) {
                continue
            }
            val feedKey = canonicalUrlKey(item.feedUrl).takeIf { it.isNotEmpty() }
            val archiveKey = item.archiveIdentifier
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
                ?.let { "archive:$it" }
            if (feedKey == null && archiveKey == null) continue

            val normTitle = canonicalTextKey(item.title)
            val normAuthor = canonicalTextKey(item.subtitle)
            val titleAuthorKey = if (normAuthor.isNotBlank() || normTitle.length >= 8) {
                "$normTitle|$normAuthor"
            } else {
                null
            }

            val existing = feedKey?.let { byFeedKey[it] }
                ?: archiveKey?.let { byArchiveKey[it] }
                ?: titleAuthorKey?.let { byTitleAuthorKey[it] }

            if (existing == null) {
                val group = MutableAudiobookGroup(
                    bestItem = item,
                    bestQuality = audiobookBaseQuality(item),
                    bestRank = candidate.providerRank,
                    providers = linkedSetOf(item.provider),
                )
                groups.add(group)
                if (feedKey != null) byFeedKey[feedKey] = group
                if (archiveKey != null) byArchiveKey[archiveKey] = group
                if (titleAuthorKey != null) byTitleAuthorKey[titleAuthorKey] = group
            } else {
                existing.merge(candidate)
                if (feedKey != null) byFeedKey.putIfAbsent(feedKey, existing)
                if (archiveKey != null) byArchiveKey.putIfAbsent(archiveKey, existing)
                if (titleAuthorKey != null) byTitleAuthorKey.putIfAbsent(titleAuthorKey, existing)
            }
        }

        val normQuery = canonicalTextKey(query)
        val wholeWordRegex = if (normQuery.isNotBlank()) {
            Regex("(^|\\s)${Regex.escape(normQuery)}(\\s|$)")
        } else {
            null
        }
        val normDeviceLang = canonicalTextKey(deviceLanguage)

        return groups
            .map { group ->
                val score = scoreAudiobookGroup(
                    group = group,
                    normQuery = normQuery,
                    wholeWordRegex = wholeWordRegex,
                    normDeviceLang = normDeviceLang,
                    preferredLanguages = preferredLanguages,
                )
                ScoredAudiobook(item = group.bestItem, score = score, bestRank = group.bestRank)
            }
            .sortedWith(
                compareByDescending<ScoredAudiobook> { it.score }
                    .thenBy { it.bestRank }
                    .thenBy { it.item.title.lowercase(Locale.ROOT) },
            )
            .take(limit)
            .map { it.item }
    }

    /**
     * Converts Internet Archive item metadata and file listings into a [ParsedFeed] with
     * deduplicated, naturally sorted audio chapters.
     */
    fun buildArchiveAudiobookChapters(
        identifier: String,
        meta: ArchiveMetadataResponse,
    ): ParsedFeed {
        val cleanId = identifier.trim()
        val artworkUrl = if (cleanId.isNotEmpty()) {
            "https://archive.org/services/img/$cleanId"
        } else {
            null
        }
        val title = meta.metadata.title.firstArchiveString().ifBlank { cleanId }
        val author = meta.metadata.creator.firstArchiveString()
        val description = meta.metadata.description.firstArchiveString()
        val websiteUrl = cleanId.takeIf { it.isNotEmpty() }?.let { "https://archive.org/details/$it" }

        if (cleanId.isEmpty() || meta.files.isEmpty()) {
            return ParsedFeed(
                title = title,
                author = author,
                description = description,
                websiteUrl = websiteUrl,
                artworkUrl = artworkUrl,
                episodes = emptyList(),
            )
        }

        val audioCandidates = meta.files.filter { file ->
            val name = file.name.trim()
            if (name.isEmpty()) return@filter false
            val fileNameOnly = name.substringAfterLast('/')
            if (fileNameOnly.startsWith("._") || name.startsWith("__MACOSX/", ignoreCase = true)) {
                return@filter false
            }
            val lower = name.lowercase(Locale.ROOT)
            lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".m4b")
        }

        val mp3Files = audioCandidates.filter { it.name.lowercase(Locale.ROOT).endsWith(".mp3") }
        val selectedFiles = if (mp3Files.isNotEmpty()) {
            dedupeMp3Variants(mp3Files)
        } else {
            val m4bFiles = audioCandidates.filter { it.name.lowercase(Locale.ROOT).endsWith(".m4b") }
            if (m4bFiles.isNotEmpty()) m4bFiles else audioCandidates
        }

        val sortedFiles = selectedFiles.sortedWith { a, b ->
            val trackCmp = parseTrackNumber(a.track).compareTo(parseTrackNumber(b.track))
            if (trackCmp != 0) {
                trackCmp
            } else {
                naturalCompare(a.name.substringAfterLast('/'), b.name.substringAfterLast('/'))
            }
        }

        val encodedId = encodePathSegment(cleanId)
        val episodes = sortedFiles.map { file ->
            val encodedName = file.name.trimStart('/')
                .split('/')
                .joinToString("/") { encodePathSegment(it) }
            val lower = file.name.lowercase(Locale.ROOT)
            val mimeType = when {
                lower.endsWith(".mp3") -> "audio/mpeg"
                lower.endsWith(".ogg") -> "audio/ogg"
                lower.endsWith(".m4b") -> "audio/mp4"
                else -> "audio/mpeg"
            }
            val fallbackTitle = file.name
                .substringAfterLast('/')
                .substringBeforeLast('.')
                .replace('_', ' ')
                .trim()
            val episodeTitle = file.title?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle

            ParsedEpisode(
                guid = "archive:$cleanId:${file.name}",
                title = episodeTitle,
                descriptionHtml = "",
                audioUrl = "https://archive.org/download/$encodedId/$encodedName",
                mimeType = mimeType,
                durationMs = parseArchiveLengthMs(file.length),
                publishedAt = 0L,
                artworkUrl = artworkUrl,
                chaptersUrl = null,
            )
        }

        return ParsedFeed(
            title = title,
            author = author,
            description = description,
            websiteUrl = websiteUrl,
            artworkUrl = artworkUrl,
            episodes = episodes,
        )
    }

    private fun dedupeMp3Variants(mp3Files: List<ArchiveFileDto>): List<ArchiveFileDto> {
        val bestByStem = LinkedHashMap<String, Pair<Int, ArchiveFileDto>>(mp3Files.size)
        for (file in mp3Files) {
            val fileName = file.name.substringAfterLast('/').lowercase(Locale.ROOT)
            val (stem, qualityTier) = when {
                fileName.endsWith("_64kb.mp3") -> fileName.removeSuffix("_64kb.mp3") to 1
                fileName.endsWith("_128kb.mp3") -> fileName.removeSuffix("_128kb.mp3") to 2
                else -> {
                    val isLowFormat = file.format.contains("64kbps", ignoreCase = true)
                    fileName.removeSuffix(".mp3") to if (isLowFormat) 1 else 3
                }
            }
            val current = bestByStem[stem]
            if (current == null || qualityTier > current.first) {
                bestByStem[stem] = qualityTier to file
            }
        }
        return bestByStem.values.map { it.second }
    }

    private fun parseTrackNumber(track: String?): Int {
        val raw = track?.trim()?.substringBefore('/')?.trim().orEmpty()
        if (raw.isEmpty()) return Int.MAX_VALUE
        val match = TRACK_LEADING_DIGITS_REGEX.find(raw) ?: return Int.MAX_VALUE
        return match.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
    }

    internal fun parseArchiveLengthMs(length: String?): Long {
        val trimmed = length?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        if (':' in trimmed) {
            val parts = trimmed.split(':')
            if (parts.size !in 2..3) return 0L
            val seconds = parts.last().toDoubleOrNull() ?: return 0L
            if (!seconds.isFinite() || seconds < 0.0) return 0L
            var totalSeconds = seconds
            var multiplier = 60L
            for (index in parts.size - 2 downTo 0) {
                val value = parts[index].trim().toLongOrNull() ?: return 0L
                if (value < 0L) return 0L
                totalSeconds += value * multiplier
                multiplier *= 60L
            }
            return (totalSeconds * 1_000.0).toLong().coerceAtLeast(0L)
        }
        val seconds = trimmed.toDoubleOrNull() ?: return 0L
        if (!seconds.isFinite() || seconds < 0.0) return 0L
        return (seconds * 1_000.0).toLong().coerceAtLeast(0L)
    }

    private fun naturalCompare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < a.length && a[i].isDigit()) i++
                val startB = j
                while (j < b.length && b[j].isDigit()) j++

                val numA = a.substring(startA, i).trimStart('0')
                val numB = b.substring(startB, j).trimStart('0')
                val lenCmp = numA.length.compareTo(numB.length)
                if (lenCmp != 0) return lenCmp
                val valCmp = numA.compareTo(numB)
                if (valCmp != 0) return valCmp
                val rawLenCmp = (i - startA).compareTo(j - startB)
                if (rawLenCmp != 0) return rawLenCmp
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return a.length.compareTo(b.length)
    }

    private fun encodePathSegment(segment: String): String {
        return URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
    }

    private fun scorePodcastGroup(
        group: MutablePodcastGroup,
        normQuery: String,
        wholeWordRegex: Regex?,
        preferredLanguages: Set<String> = emptySet(),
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

        if (preferredLanguages.isNotEmpty() &&
            ContentLanguageFilter.isExplicitLanguageMatch(item.language, preferredLanguages)
        ) {
            score += 18.0
        }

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
        preferredLanguages: Set<String> = emptySet(),
        strictLanguageFilter: Boolean = true,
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

        if (preferredLanguages.isNotEmpty() &&
            ContentLanguageFilter.isExplicitLanguageMatch(item.language, preferredLanguages)
        ) {
            score += if (strictLanguageFilter) 18.0 else 6.0
        }

        if (item.streamUrl.startsWith("https://", ignoreCase = true)) score += 6.0
        score += radioPerceptualScore(item)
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

    private fun audiobookProviderWeight(provider: DirectoryProvider): Double = when (provider) {
        DirectoryProvider.LIBRIVOX -> 20.0
        DirectoryProvider.INTERNET_ARCHIVE -> 14.0
        else -> 8.0
    }

    private fun audiobookBaseQuality(item: AudiobookSearchResult): Double {
        var quality = audiobookProviderWeight(item.provider)
        if (item.feedUrl.startsWith("https://", ignoreCase = true) ||
            item.feedUrl.startsWith("http://", ignoreCase = true)
        ) {
            quality += 6.0
        }
        if (!item.artworkUrl.isNullOrBlank()) quality += 3.0
        if (item.subtitle.isNotBlank()) quality += 2.0
        if (item.language.isNotBlank()) quality += 1.0
        if (item.totalTime.isNotBlank()) quality += 1.0
        return quality
    }

    private fun scoreAudiobookGroup(
        group: MutableAudiobookGroup,
        normQuery: String,
        wholeWordRegex: Regex?,
        normDeviceLang: String,
        preferredLanguages: Set<String> = emptySet(),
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

        val providerWeight = group.providers.maxOfOrNull(::audiobookProviderWeight) ?: 8.0
        score += providerWeight
        score += 10.0 * (group.providers.size - 1)

        val matchesLanguage = if (preferredLanguages.isNotEmpty()) {
            ContentLanguageFilter.isExplicitLanguageMatch(item.language, preferredLanguages)
        } else {
            normDeviceLang.isNotBlank() && audiobookLanguageMatches(item.language, normDeviceLang)
        }
        if (matchesLanguage) {
            score += 18.0
        }

        if (!item.artworkUrl.isNullOrBlank()) score += 4.0
        if (item.feedUrl.startsWith("https://", ignoreCase = true)) score += 2.0
        if (item.subtitle.isNotBlank()) score += 2.0
        if (item.totalTime.isNotBlank()) score += 1.0

        score += (15 - group.bestRank).coerceAtLeast(0) * 0.4
        return score
    }

    internal fun audiobookLanguageMatches(bookLanguage: String, deviceLanguage: String): Boolean {
        val normBook = canonicalTextKey(bookLanguage)
        val normDevice = canonicalTextKey(deviceLanguage).take(2)
        if (normBook.isEmpty() || normDevice.isEmpty()) return false

        val aliases = LANGUAGE_ALIASES[normDevice] ?: setOf(normDevice)
        if (normBook in aliases) return true
        val tokens = normBook.split(' ')
        return tokens.any { it in aliases }
    }

    private fun podcastBaseQuality(item: PodcastSearchResult): Double {
        var quality = podcastProviderWeight(item.provider)
        if (!item.artworkUrl.isNullOrBlank()) {
            quality += if (isLowResArtwork(item.artworkUrl)) 4.0 else 6.0
        }
        if (item.feedUrl.startsWith("https://", ignoreCase = true)) quality += 4.0
        if (item.subtitle.isNotBlank()) quality += 3.0
        if (item.language.isNotBlank()) quality += 1.0
        return quality
    }

    private fun radioPerceptualScore(item: RadioStationResult): Double {
        val tierScore = when (RadioAudioQuality.tierFor(item.codec, item.bitrateKbps, item.isHls)) {
            RadioQualityTier.LOSSLESS -> 8.0
            RadioQualityTier.HIFI -> 6.5
            RadioQualityTier.HQ -> 4.5
            RadioQualityTier.STANDARD -> if (item.bitrateKbps >= 64) 2.0 else 0.0
        }
        val modernBonus = if (RadioAudioQuality.isModernCodec(item.codec, item.isHls)) 2.0 else 0.0
        val effectiveBonus = RadioAudioQuality.effectiveQualityKbps(item.codec, item.bitrateKbps, item.isHls)
            .coerceIn(0, 320) / 320.0
        return tierScore + modernBonus + effectiveBonus
    }

    private fun radioBaseQuality(item: RadioStationResult): Double {
        var quality = radioProviderWeight(item.provider)
        if (item.streamUrl.startsWith("https://", ignoreCase = true)) quality += 4.0
        quality += radioPerceptualScore(item)
        if (!item.artworkUrl.isNullOrBlank()) quality += 2.0
        if (item.language.isNotBlank()) quality += 1.0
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
                language = primary.language.ifBlank { secondary.language },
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
                language = primary.language.ifBlank { secondary.language },
            )
        }
    }

    private class MutableAudiobookGroup(
        var bestItem: AudiobookSearchResult,
        var bestQuality: Double,
        var bestRank: Int,
        val providers: MutableSet<DirectoryProvider>,
    ) {
        fun merge(candidate: RankedAudiobookCandidate) {
            providers.add(candidate.item.provider)
            bestRank = minOf(bestRank, candidate.providerRank)

            val candidateQuality = audiobookBaseQuality(candidate.item)
            val (primary, secondary) = if (candidateQuality > bestQuality) {
                bestQuality = candidateQuality
                candidate.item to bestItem
            } else {
                bestItem to candidate.item
            }

            val mergedFeedUrl = when {
                primary.feedUrl.startsWith("archive://", ignoreCase = true) &&
                    (secondary.feedUrl.startsWith("http://", ignoreCase = true) ||
                        secondary.feedUrl.startsWith("https://", ignoreCase = true)) -> secondary.feedUrl
                primary.feedUrl.startsWith("http://", ignoreCase = true) &&
                    secondary.feedUrl.startsWith("https://", ignoreCase = true) -> secondary.feedUrl
                else -> primary.feedUrl
            }

            bestItem = primary.copy(
                subtitle = primary.subtitle.ifBlank { secondary.subtitle },
                artworkUrl = pickBetterArtwork(primary.artworkUrl, secondary.artworkUrl),
                feedUrl = mergedFeedUrl,
                archiveIdentifier = primary.archiveIdentifier?.takeIf { it.isNotBlank() }
                    ?: secondary.archiveIdentifier?.takeIf { it.isNotBlank() },
                language = primary.language.ifBlank { secondary.language },
                totalTime = primary.totalTime.ifBlank { secondary.totalTime },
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

    private data class ScoredAudiobook(
        val item: AudiobookSearchResult,
        val score: Double,
        val bestRank: Int,
    )
}
