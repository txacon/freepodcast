package com.freepodcast.domain.model

import java.util.Locale

enum class DirectoryProvider {
    ITUNES,
    APPLE_CHARTS,
    FYYD,
    GPODDER,
    PODCAST_INDEX,
    RADIO_BROWSER,
    SOMAFM,
    RADIO_GARDEN,
    LIBRIVOX,
    INTERNET_ARCHIVE,
}

sealed interface DirectoryItem {
    val provider: DirectoryProvider
    val title: String
    val subtitle: String
    val artworkUrl: String?
}

data class PodcastSearchResult(
    override val provider: DirectoryProvider,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val feedUrl: String,
    val language: String = "",
) : DirectoryItem

data class RadioStationResult(
    override val provider: DirectoryProvider = DirectoryProvider.RADIO_BROWSER,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val streamUrl: String,
    val codec: String,
    val bitrateKbps: Int,
    val isHls: Boolean,
    val countryCode: String,
    val language: String = "",
) : DirectoryItem

data class AudiobookSearchResult(
    override val provider: DirectoryProvider,
    override val title: String,
    override val subtitle: String,
    override val artworkUrl: String?,
    val feedUrl: String,
    val archiveIdentifier: String? = null,
    val language: String = "",
    val totalTime: String = "",
) : DirectoryItem

enum class RadioQualityFilter {
    ALL,
    HQ_128,
    HIFI_192,
    MODERN_CODEC,
}

enum class RadioQualityTier {
    LOSSLESS,
    HIFI,
    HQ,
    STANDARD,
}

/**
 * Pure JVM-testable perceptual audio quality evaluator for live radio streams across
 * lossless, modern psychoacoustic (Opus, HE-AAC/AAC+, AAC, Ogg Vorbis), legacy MP3, and HLS.
 */
object RadioAudioQuality {

    private val LOSSLESS_CODECS = setOf("FLAC", "ALAC", "WAV", "PCM")
    private val MODERN_CODECS = setOf("FLAC", "OPUS", "AAC+", "AAC", "OGG")

    fun normalizeCodec(rawCodec: String, isHls: Boolean = false): String {
        val upper = rawCodec.trim().uppercase(Locale.ROOT)
        if (upper.isEmpty()) return if (isHls) "HLS" else ""
        return when (upper) {
            "AAC+", "HE-AAC", "EAAC+", "HE-AACV2", "AAC+V2" -> "AAC+"
            "AAC", "M4A", "MP4A" -> "AAC"
            "OPUS" -> "OPUS"
            "FLAC" -> "FLAC"
            "ALAC" -> "ALAC"
            "WAV" -> "WAV"
            "PCM" -> "PCM"
            "OGG", "VORBIS" -> "OGG"
            "MP3", "MPEG" -> "MP3"
            else -> upper
        }
    }

    fun effectiveQualityKbps(codec: String, bitrateKbps: Int, isHls: Boolean = false): Int {
        val normalized = normalizeCodec(codec, isHls)
        if (normalized in LOSSLESS_CODECS) return 320
        if (bitrateKbps > 0) {
            return when (normalized) {
                "OPUS", "AAC+" -> (bitrateKbps * 2.0).toInt()
                "AAC" -> (bitrateKbps * 1.5).toInt()
                "OGG" -> (bitrateKbps * 1.35).toInt()
                "MP3" -> bitrateKbps
                "HLS" -> maxOf(bitrateKbps, 140)
                else -> (bitrateKbps * 0.9).toInt()
            }
        }
        return if (isHls) 140 else 0
    }

    fun tierFor(codec: String, bitrateKbps: Int, isHls: Boolean = false): RadioQualityTier {
        val normalized = normalizeCodec(codec, isHls)
        if (normalized in LOSSLESS_CODECS) return RadioQualityTier.LOSSLESS
        val effective = effectiveQualityKbps(normalized, bitrateKbps, isHls)
        return when {
            effective >= 192 -> RadioQualityTier.HIFI
            effective >= 128 -> RadioQualityTier.HQ
            else -> RadioQualityTier.STANDARD
        }
    }

    fun isModernCodec(codec: String, isHls: Boolean = false): Boolean {
        if (isHls) return true
        return normalizeCodec(codec, isHls) in MODERN_CODECS
    }

    fun formatBadge(codec: String, bitrateKbps: Int, isHls: Boolean = false): String? {
        val normalized = normalizeCodec(codec, isHls)
        val tier = tierFor(normalized, bitrateKbps, isHls)
        if (tier == RadioQualityTier.LOSSLESS) {
            return "$normalized · Lossless"
        }
        if (normalized.isEmpty() && bitrateKbps <= 0) {
            return null
        }
        if (normalized == "HLS" && bitrateKbps <= 0) {
            return "HLS · HQ"
        }
        if (bitrateKbps <= 0) {
            return if (isHls) "$normalized · HQ" else normalized
        }

        val prefix = if (normalized.isNotEmpty()) "$normalized ${bitrateKbps}k" else "${bitrateKbps}k"
        return when (tier) {
            RadioQualityTier.LOSSLESS -> "$prefix · Lossless"
            RadioQualityTier.HIFI -> "$prefix · Hi-Fi"
            RadioQualityTier.HQ -> if (normalized != "MP3") "$prefix · HQ" else prefix
            RadioQualityTier.STANDARD -> prefix
        }
    }
}

fun RadioStationResult.matchesQuality(filter: RadioQualityFilter): Boolean {
    return when (filter) {
        RadioQualityFilter.ALL -> true
        RadioQualityFilter.HQ_128 -> {
            val tier = RadioAudioQuality.tierFor(codec, bitrateKbps, isHls)
            tier == RadioQualityTier.LOSSLESS ||
                tier == RadioQualityTier.HIFI ||
                tier == RadioQualityTier.HQ
        }
        RadioQualityFilter.HIFI_192 -> {
            val tier = RadioAudioQuality.tierFor(codec, bitrateKbps, isHls)
            tier == RadioQualityTier.LOSSLESS || tier == RadioQualityTier.HIFI
        }
        RadioQualityFilter.MODERN_CODEC -> RadioAudioQuality.isModernCodec(codec, isHls)
    }
}
