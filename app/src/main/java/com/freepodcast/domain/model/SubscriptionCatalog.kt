package com.freepodcast.domain.model

import com.freepodcast.core.settings.HomeSortMode
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import java.util.Locale

enum class SubscriptionFilter {
    ALL,
    FAVORITES,
    RADIOS,
    PODCASTS,
    AUDIOBOOKS,
}

/**
 * Immutable indexed snapshot of subscriptions with precomputed summary flags/sets
 * and deterministic filter/sort/reorder projections.
 */
class SubscriptionCatalog(
    val all: List<SubscriptionEntity>,
) {
    val byId: Map<Long, SubscriptionEntity> =
        if (all.isEmpty()) emptyMap() else all.associateBy { it.id }

    val hasPodcasts: Boolean = all.any { it.sourceType == SourceType.PODCAST }

    val hasAudiobooks: Boolean = all.any { it.sourceType == SourceType.AUDIOBOOK }

    val privatePodcastCount: Int = all.count { it.sourceType == SourceType.PODCAST && it.isPrivate }

    val subscribedFeedUrls: Set<String> =
        if (all.isEmpty()) emptySet() else all.mapTo(HashSet(all.size)) { it.feedUrl }

    val size: Int get() = all.size
    val isEmpty: Boolean get() = all.isEmpty()

    fun findById(id: Long): SubscriptionEntity? = byId[id]

    fun view(
        filter: SubscriptionFilter,
        sortMode: HomeSortMode,
        locale: Locale = Locale.getDefault(),
    ): List<SubscriptionEntity> {
        val filtered = when (filter) {
            SubscriptionFilter.ALL -> all
            SubscriptionFilter.FAVORITES -> all.filter { it.isFavorite }
            SubscriptionFilter.RADIOS -> all.filter { it.sourceType == SourceType.RADIO }
            SubscriptionFilter.PODCASTS -> all.filter { it.sourceType == SourceType.PODCAST }
            SubscriptionFilter.AUDIOBOOKS -> all.filter { it.sourceType == SourceType.AUDIOBOOK }
        }
        return when (sortMode) {
            HomeSortMode.CUSTOM -> filtered
            HomeSortMode.ALPHABETICAL -> filtered.sortedBy { it.title.lowercase(locale) }
            HomeSortMode.FAVORITES_FIRST -> filtered.sortedWith(
                compareByDescending<SubscriptionEntity> { it.isFavorite }
                    .thenBy { it.customOrder }
                    .thenBy { it.title.lowercase(locale) },
            )
            HomeSortMode.RECENTLY_ADDED -> filtered.sortedByDescending { it.createdAt }
        }
    }

    fun reorderSnapshot(currentOrderIds: List<Long>): List<SubscriptionEntity> {
        if (all.isEmpty()) return emptyList()
        if (currentOrderIds.isEmpty()) return all
        val retained = ArrayList<SubscriptionEntity>(all.size)
        val seenIds = HashSet<Long>(all.size)
        for (id in currentOrderIds) {
            val entity = byId[id] ?: continue
            if (seenIds.add(id)) {
                retained.add(entity)
            }
        }
        if (retained.size == all.size) return retained
        for (entity in all) {
            if (entity.id !in seenIds) {
                retained.add(entity)
            }
        }
        return retained
    }

    override fun equals(other: Any?): Boolean =
        this === other || (other is SubscriptionCatalog && all == other.all)

    override fun hashCode(): Int = all.hashCode()

    override fun toString(): String = "SubscriptionCatalog(size=${all.size})"

    companion object {
        val EMPTY = SubscriptionCatalog(emptyList())
    }
}
