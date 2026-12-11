package com.freepodcast.domain.model

import com.freepodcast.data.local.db.dao.DownloadedEpisodeItem

/**
 * Immutable indexed snapshot of completed episode downloads, preserving Room display order
 * while offering O(1) lookups by episode ID and precomputed total byte size.
 */
class DownloadedLibrary(
    val items: List<DownloadedEpisodeItem>,
) {
    val byEpisodeId: Map<Long, DownloadedEpisodeItem> =
        if (items.isEmpty()) emptyMap() else items.associateBy { it.episode.id }

    val episodeIds: Set<Long> = byEpisodeId.keys

    val totalBytes: Long = items.sumOf { it.bytesTotal.coerceAtLeast(0L) }

    val size: Int get() = items.size
    val isEmpty: Boolean get() = items.isEmpty()

    operator fun contains(episodeId: Long): Boolean = episodeId in byEpisodeId

    operator fun get(episodeId: Long): DownloadedEpisodeItem? = byEpisodeId[episodeId]

    override fun equals(other: Any?): Boolean =
        this === other || (other is DownloadedLibrary && items == other.items)

    override fun hashCode(): Int = items.hashCode()

    override fun toString(): String = "DownloadedLibrary(size=${items.size}, totalBytes=$totalBytes)"

    companion object {
        val EMPTY = DownloadedLibrary(emptyList())
    }
}
