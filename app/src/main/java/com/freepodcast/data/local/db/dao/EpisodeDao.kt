package com.freepodcast.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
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

@Dao
interface EpisodeDao {

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY published_at DESC
        LIMIT :limit
        """,
    )
    fun observeSummariesBySubscription(
        subscriptionId: Long,
        limit: Int = 200,
    ): Flow<List<EpisodeSummary>>

    @Query(
        """
        SELECT id, subscription_id, title, audio_url, duration_ms, published_at,
               artwork_url, playback_position_ms, is_played
        FROM episodes
        WHERE is_played = 0
        ORDER BY published_at DESC
        LIMIT :limit
        """,
    )
    fun observeRecentUnplayedSummaries(limit: Int = 50): Flow<List<EpisodeSummary>>

    @Query("SELECT * FROM episodes WHERE id = :episodeId")
    suspend fun getById(episodeId: Long): EpisodeEntity?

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
}
