package com.freepodcast.domain.model

import com.freepodcast.data.repository.EpisodeChapter

/**
 * Immutable sorted chapter timeline providing O(log N) lookup and chapter navigation.
 */
class ChapterTimeline private constructor(
    val chapters: List<EpisodeChapter>,
) {
    val isEmpty: Boolean get() = chapters.isEmpty()
    val size: Int get() = chapters.size

    /**
     * Returns the largest index `i` where `chapters[i].startMs <= positionMs`,
     * or `-1` if [chapters] is empty or [positionMs] precedes the first chapter.
     */
    fun indexAt(positionMs: Long): Int {
        if (chapters.isEmpty() || positionMs < chapters[0].startMs) return -1
        var low = 0
        var high = chapters.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (chapters[mid].startMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    fun currentAt(positionMs: Long): EpisodeChapter? {
        val index = indexAt(positionMs)
        return if (index >= 0) chapters[index] else null
    }

    fun nextAfter(positionMs: Long): EpisodeChapter? {
        val nextIndex = indexAt(positionMs) + 1
        return chapters.getOrNull(nextIndex)
    }

    fun previousBefore(
        positionMs: Long,
        restartThresholdMs: Long = 3_000L,
    ): EpisodeChapter? {
        val index = indexAt(positionMs)
        if (index < 0) return null
        val current = chapters[index]
        if (positionMs - current.startMs > restartThresholdMs.coerceAtLeast(0L)) {
            return current
        }
        return if (index > 0) chapters[index - 1] else null
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is ChapterTimeline && chapters == other.chapters)

    override fun hashCode(): Int = chapters.hashCode()

    override fun toString(): String = "ChapterTimeline(size=${chapters.size})"

    companion object {
        val EMPTY = ChapterTimeline(emptyList())

        fun from(rawChapters: List<EpisodeChapter>): ChapterTimeline {
            if (rawChapters.isEmpty()) return EMPTY
            var alreadySorted = true
            for (i in 1 until rawChapters.size) {
                if (rawChapters[i].startMs < rawChapters[i - 1].startMs) {
                    alreadySorted = false
                    break
                }
            }
            val normalized = if (alreadySorted) {
                rawChapters
            } else {
                rawChapters.sortedBy { it.startMs }
            }
            return ChapterTimeline(normalized)
        }
    }
}
