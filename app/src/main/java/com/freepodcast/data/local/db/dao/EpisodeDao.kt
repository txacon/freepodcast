package com.freepodcast.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.EpisodeEntity
import kotlinx.coroutines.flow.Flow

/**
 * Lightweight projection omitting `description_html` to avoid loading megabytes of HTML
 * show notes into CursorWindows when rendering episode lists.
 */
data class EpisodeSummary(
    val id: Long,
    @ColumnInfo(name = "subscription_id") val subscriptionId: Long,
    val title: String,
    @ColumnInfo(name = "audio_url") val audioUrl: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "published_at") val publishedAt: Long,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
    @ColumnInfo(name = "playback_position_ms") val playbackPositionMs: Long,
    @ColumnInfo(name = "is_played") val isPlayed: Boolean,
)

data class RecentEpisodeItem(
    @Embedded val episode: EpisodeSummary,
    @ColumnInfo(name = "show_title") val showTitle: String,
)

data class EpisodeProgressSnapshot(
    @ColumnInfo(name = "id") val episodeId: Long,
    @ColumnInfo(name = "subscription_id") val subscriptionId: Long,
    @ColumnInfo(name = "guid") val guid: String,
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "is_played") val isPlayed: Boolean,
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long?,
)

data class EpisodeStubProjection(
    val id: Long,
    @ColumnInfo(name = "subscription_id") val subscriptionId: Long,
    val guid: String,
    val title: String,
    @ColumnInfo(name = "audio_url") val audioUrl: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "published_at") val publishedAt: Long,
    @ColumnInfo(name = "artwork_url") val artworkUrl: String?,
)

data class EpisodeGuidId(
    val id: Long,
    val guid: String,
)

data class EpisodeProgressMeta(
    val id: Long,
    @ColumnInfo(name = "subscription_id") val subscriptionId: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
    @ColumnInfo(name = "playback_position_ms") val playbackPositionMs: Long,
)

data class EpisodeDownloadMeta(
    val id: Long,
    val title: String,
    @ColumnInfo(name = "audio_url") val audioUrl: String,
)

enum class EpisodeSortOrder {
    NEWEST,
    OLDEST,
    SHORTEST,
    UNPLAYED_FIRST,
}

@Dao
interface EpisodeDao {

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY published_at DESC, id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getSubscriptionEpisodesNewest(
        subscriptionId: Long,
        limit: Int,
        offset: Int,
    ): List<EpisodeSummary>

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY published_at ASC, id ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getSubscriptionEpisodesOldest(
        subscriptionId: Long,
        limit: Int,
        offset: Int,
    ): List<EpisodeSummary>

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY duration_ms ASC, id ASC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getSubscriptionEpisodesShortest(
        subscriptionId: Long,
        limit: Int,
        offset: Int,
    ): List<EpisodeSummary>

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY is_played ASC, published_at DESC, id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getSubscriptionEpisodesUnplayedFirst(
        subscriptionId: Long,
        limit: Int,
        offset: Int,
    ): List<EpisodeSummary>

    @Query(
        """
        SELECT e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title
        FROM episodes e
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        WHERE e.is_played = 0
        ORDER BY e.published_at DESC, e.id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun getRecentUnplayedPage(
        limit: Int,
        offset: Int,
    ): List<RecentEpisodeItem>

    @Query(
        """
        SELECT e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title
        FROM episodes e
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        WHERE e.is_played = 0
          AND e.playback_position_ms >= :minPositionMs
          AND e.last_played_at IS NOT NULL
        ORDER BY e.last_played_at DESC, e.id DESC
        LIMIT :limit
        """,
    )
    fun observeInProgressEpisodes(
        minPositionMs: Long,
        limit: Int = 8,
    ): Flow<List<RecentEpisodeItem>>

    @Query(
        """
        SELECT e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title
        FROM episodes e
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        WHERE e.title LIKE :likePattern ESCAPE '\'
           OR s.title LIKE :likePattern ESCAPE '\'
        ORDER BY e.published_at DESC, e.id DESC
        LIMIT :limit
        """,
    )
    suspend fun searchLocalEpisodes(
        likePattern: String,
        limit: Int = 40,
    ): List<RecentEpisodeItem>

    @Query(
        """
        UPDATE episodes
        SET is_played = :isPlayed,
            playback_position_ms = :positionMs,
            last_played_at = :playedAt
        WHERE id = :episodeId
        """,
    )
    suspend fun setPlayedState(
        episodeId: Long,
        isPlayed: Boolean,
        positionMs: Long,
        playedAt: Long?,
    )

    @Query("SELECT * FROM episodes WHERE id = :episodeId")
    suspend fun getById(episodeId: Long): EpisodeEntity?

    @Query("SELECT * FROM episodes WHERE id IN (:ids)")
    suspend fun getEpisodesByIds(ids: List<Long>): List<EpisodeEntity>

    @Query(
        """
        SELECT id, subscription_id, guid, title, audio_url, mime_type, duration_ms, published_at, artwork_url
        FROM episodes
        WHERE id IN (:ids)
        """,
    )
    suspend fun getStubsByIds(ids: List<Long>): List<EpisodeStubProjection>

    @Query(
        """
        SELECT id, guid
        FROM episodes
        WHERE subscription_id = :subscriptionId AND guid IN (:guids)
        """,
    )
    suspend fun getGuidIdsBySubscriptionAndGuids(
        subscriptionId: Long,
        guids: List<String>,
    ): List<EpisodeGuidId>

    @Query(
        """
        SELECT id, subscription_id, duration_ms, playback_position_ms
        FROM episodes
        WHERE id = :episodeId
        """,
    )
    suspend fun getProgressMetaById(episodeId: Long): EpisodeProgressMeta?

    @Query(
        """
        SELECT id, title, audio_url
        FROM episodes
        WHERE id = :episodeId
        """,
    )
    suspend fun getDownloadMetaById(episodeId: Long): EpisodeDownloadMeta?

    /**
     * Inserts newly discovered episodes without overwriting existing playback progress or played flags.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNewEpisodes(episodes: List<EpisodeEntity>): List<Long>

    @Query(
        """
        UPDATE episodes
        SET playback_position_ms = :positionMs,
            duration_ms = CASE WHEN :durationMs > 0 THEN :durationMs ELSE duration_ms END,
            is_played = :isPlayed,
            last_played_at = :playedAt
        WHERE id = :episodeId
        """,
    )
    suspend fun updateProgress(
        episodeId: Long,
        positionMs: Long,
        durationMs: Long,
        isPlayed: Boolean,
        playedAt: Long,
    )

    @Query(
        """
        SELECT id, subscription_id, guid, playback_position_ms AS position_ms,
               duration_ms, is_played, last_played_at
        FROM episodes
        WHERE playback_position_ms > 0 OR is_played = 1
        """,
    )
    suspend fun getProgressSnapshots(): List<EpisodeProgressSnapshot>

    @Query("SELECT * FROM episodes WHERE subscription_id = :subscriptionId AND guid IN (:guids)")
    suspend fun getBySubscriptionAndGuids(subscriptionId: Long, guids: List<String>): List<EpisodeEntity>

    @Query(
        """
        SELECT guid FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY published_at DESC, id DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentGuids(subscriptionId: Long, limit: Int = 30): List<String>

    @Query(
        """
        UPDATE episodes
        SET playback_position_ms = :positionMs,
            duration_ms = CASE WHEN :durationMs > 0 THEN :durationMs ELSE duration_ms END,
            is_played = :isPlayed,
            last_played_at = COALESCE(:playedAt, last_played_at)
        WHERE subscription_id = :subscriptionId AND guid = :guid
        """,
    )
    suspend fun restoreProgress(
        subscriptionId: Long,
        guid: String,
        positionMs: Long,
        durationMs: Long,
        isPlayed: Boolean,
        playedAt: Long?,
    )

    @Query(
        """
        DELETE FROM episodes
        WHERE subscription_id = :subscriptionId
          AND playback_position_ms = 0
          AND is_played = 0
          AND id NOT IN (SELECT episode_id FROM downloads)
          AND id NOT IN (SELECT episode_id FROM playback_queue)
          AND id NOT IN (SELECT episode_id FROM bookmarks)
          AND id NOT IN (
              SELECT id FROM episodes
              WHERE subscription_id = :subscriptionId
              ORDER BY published_at DESC, id DESC
              LIMIT :keepCount
          )
        """,
    )
    suspend fun pruneOldEpisodes(subscriptionId: Long, keepCount: Int = 250): Int
}
