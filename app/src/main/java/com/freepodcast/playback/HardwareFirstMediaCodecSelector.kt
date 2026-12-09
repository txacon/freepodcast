package com.freepodcast.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Prioritizes hardware-accelerated [MediaCodecInfo] decoders (DSP / SoC audio codecs)
 * over software decoders for AAC, MP3, and Opus to minimize CPU wakeups and battery drain.
 */
@OptIn(UnstableApi::class)
object HardwareFirstMediaCodecSelector : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean,
    ): List<MediaCodecInfo> {
        val defaultDecoders = MediaCodecSelector.DEFAULT.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder,
        )
        return defaultDecoders.sortedByDescending { it.hardwareAccelerated }
    }
}
