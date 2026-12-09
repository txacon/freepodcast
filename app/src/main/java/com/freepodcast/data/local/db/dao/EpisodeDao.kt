package com.freepodcast.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.EpisodeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EpisodeDao {

    @Query(
        """
        SELECT * FROM episodes
        WHERE subscription_id = :subscriptionId
        ORDER BY published_at DESC
        """,
    )
    fun observeBySubscription(subscriptionId: Long): Flow<List<EpisodeEntity>>

    @Query(
        """
        SELECT * FROM episodes
        WHERE is_played = 0
        ORDER BY published_at DESC
        LIMIT :limit
        """,
    )
    fun observeRecentUnplayed(limit: Int = 50): Flow<List<EpisodeEntity>>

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
