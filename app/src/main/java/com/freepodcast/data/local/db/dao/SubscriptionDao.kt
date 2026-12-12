package com.freepodcast.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.SourceType
import com.freepodcast.data.local.db.entity.SubscriptionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {

    @Query("SELECT * FROM subscriptions ORDER BY custom_order ASC, title ASC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY custom_order ASC, title ASC")
    suspend fun getAll(): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE source_type = :type")
    suspend fun getByType(type: SourceType): List<SubscriptionEntity>

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun getById(id: Long): SubscriptionEntity?

    @Query("SELECT * FROM subscriptions WHERE feed_url = :feedUrl LIMIT 1")
    suspend fun getByFeedUrl(feedUrl: String): SubscriptionEntity?

    @Query("SELECT feed_url FROM subscriptions")
    fun observeSubscribedFeedUrls(): Flow<List<String>>

    @Query("SELECT feed_url FROM subscriptions WHERE source_type = 'RADIO' AND is_favorite = 1")
    fun observeFavoriteRadioUrls(): Flow<List<String>>

    @Query("SELECT * FROM subscriptions WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<SubscriptionEntity>

    @Query("SELECT feed_url FROM subscriptions WHERE feed_url IN (:feedUrls)")
    suspend fun getExistingFeedUrls(feedUrls: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(subscription: SubscriptionEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(subscriptions: List<SubscriptionEntity>): List<Long>

    @Query(
        """
        UPDATE subscriptions
        SET title = :title,
            author = :author,
            description = :description,
            artwork_url = COALESCE(:artworkUrl, artwork_url),
            website_url = COALESCE(:websiteUrl, website_url),
            http_etag = :etag,
            http_last_modified = :lastModified,
            last_synced_at = :syncedAt
        WHERE id = :id
        """,
    )
    suspend fun updateSyncMetadata(
        id: Long,
        title: String,
        author: String,
        description: String,
        artworkUrl: String?,
        websiteUrl: String?,
        etag: String?,
        lastModified: String?,
        syncedAt: Long,
    )

    @Query("UPDATE subscriptions SET is_favorite = :isFavorite WHERE id = :id")
    suspend fun setFavorite(id: Long, isFavorite: Boolean)

    @Query("UPDATE subscriptions SET auto_cleanup_played = :enabled WHERE id = :id")
    suspend fun setAutoCleanup(id: Long, enabled: Boolean)

    @Query("UPDATE subscriptions SET auto_download_new = :enabled WHERE id = :id")
    suspend fun setAutoDownloadNew(id: Long, enabled: Boolean)

    @Query("UPDATE subscriptions SET preferred_speed = :speed WHERE id = :id")
    suspend fun setPreferredSpeed(id: Long, speed: Float?)

    @Query("UPDATE subscriptions SET custom_order = :order WHERE id = :id")
    suspend fun updateCustomOrder(id: Long, order: Int)

    @Query("SELECT MAX(custom_order) FROM subscriptions")
    suspend fun getMaxCustomOrder(): Int?

    @Query("UPDATE subscriptions SET is_private = :isPrivate WHERE id = :id")
    suspend fun setPrivate(id: Long, isPrivate: Boolean)

    @Query("UPDATE subscriptions SET skip_intro_sec = :skipIntroSec, skip_outro_sec = :skipOutroSec WHERE id = :id")
    suspend fun setSkipIntroOutro(id: Long, skipIntroSec: Int, skipOutroSec: Int)

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun deleteById(id: Long)
}
