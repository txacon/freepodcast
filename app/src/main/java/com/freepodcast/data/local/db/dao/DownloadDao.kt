package com.freepodcast.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.DownloadStatus
import com.freepodcast.data.local.db.entity.EpisodeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY downloaded_at DESC")
    fun observeByStatus(status: DownloadStatus = DownloadStatus.COMPLETED): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT e.* FROM episodes e
        INNER JOIN downloads d ON e.id = d.episode_id
        WHERE d.status = 'COMPLETED'
        ORDER BY d.downloaded_at DESC
        """,
    )
    fun observeDownloadedEpisodes(): Flow<List<EpisodeEntity>>

    @Query("SELECT * FROM downloads WHERE episode_id = :episodeId")
    suspend fun getByEpisodeId(episodeId: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE system_download_id IN (:systemDownloadIds)")
    suspend fun getBySystemDownloadIds(systemDownloadIds: List<Long>): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(downloads: List<DownloadEntity>)

    /**
     * Returns completed downloads belonging to played episodes whose subscription enables auto-cleanup.
     */
    @Query(
        """
        SELECT d.* FROM downloads d
        INNER JOIN episodes e ON d.episode_id = e.id
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        WHERE d.status = 'COMPLETED'
          AND e.is_played = 1
          AND s.auto_cleanup_played = 1
        """,
    )
    suspend fun getEligibleForAutoCleanup(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE episode_id IN (:episodeIds)")
    suspend fun deleteByEpisodeIds(episodeIds: List<Long>)
}
