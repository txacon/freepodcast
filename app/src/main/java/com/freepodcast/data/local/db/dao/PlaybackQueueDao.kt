package com.freepodcast.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.PlaybackQueueEntity
import kotlinx.coroutines.flow.Flow

data class QueueEpisodeItem(
    @ColumnInfo(name = "queue_position") val queuePosition: Int,
    @Embedded val episode: EpisodeSummary,
    @ColumnInfo(name = "show_title") val showTitle: String,
    @ColumnInfo(name = "skip_intro_sec") val skipIntroSec: Int = 0,
    @ColumnInfo(name = "skip_outro_sec") val skipOutroSec: Int = 0,
)

@Dao
interface PlaybackQueueDao {

    @Query(
        """
        SELECT q.position AS queue_position,
               e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title,
               s.skip_intro_sec AS skip_intro_sec,
               s.skip_outro_sec AS skip_outro_sec
        FROM playback_queue q
        INNER JOIN episodes e ON q.episode_id = e.id
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        ORDER BY q.position ASC
        """,
    )
    fun observeQueueItems(): Flow<List<QueueEpisodeItem>>

    @Query(
        """
        SELECT q.position AS queue_position,
               e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title,
               s.skip_intro_sec AS skip_intro_sec,
               s.skip_outro_sec AS skip_outro_sec
        FROM playback_queue q
        INNER JOIN episodes e ON q.episode_id = e.id
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        ORDER BY q.position ASC
        """,
    )
    suspend fun getQueueItems(): List<QueueEpisodeItem>

    @Query("SELECT episode_id FROM playback_queue ORDER BY position ASC")
    suspend fun getEpisodeIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<PlaybackQueueEntity>)

    @Query("DELETE FROM playback_queue WHERE episode_id = :episodeId")
    suspend fun deleteByEpisodeId(episodeId: Long)

    @Query("DELETE FROM playback_queue")
    suspend fun clearAll()
}
