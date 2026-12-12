package com.freepodcast.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.DownloadStatus
import kotlinx.coroutines.flow.Flow

data class DownloadedEpisodeItem(
    @Embedded val episode: EpisodeSummary,
    @ColumnInfo(name = "show_title") val showTitle: String,
    @ColumnInfo(name = "local_file_uri") val localFileUri: String?,
    @ColumnInfo(name = "bytes_total") val bytesTotal: Long,
    @ColumnInfo(name = "downloaded_at") val downloadedAt: Long?,
)

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY downloaded_at DESC")
    fun observeByStatus(status: DownloadStatus = DownloadStatus.COMPLETED): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT e.id, e.subscription_id, e.title, e.audio_url, e.duration_ms, e.published_at,
               e.artwork_url, e.playback_position_ms, e.is_played,
               s.title AS show_title,
               d.local_file_uri,
               d.bytes_total,
               d.downloaded_at
        FROM episodes e
        INNER JOIN downloads d ON e.id = d.episode_id
        INNER JOIN subscriptions s ON e.subscription_id = s.id
        WHERE d.status = 'COMPLETED'
        ORDER BY d.downloaded_at DESC
        """,
    )
    fun observeDownloadedEpisodeItems(): Flow<List<DownloadedEpisodeItem>>

    @Query("SELECT * FROM downloads WHERE episode_id = :episodeId")
    suspend fun getByEpisodeId(episodeId: Long): DownloadEntity?

    @Query(
        """
        SELECT d.* FROM downloads d
        INNER JOIN episodes e ON d.episode_id = e.id
        WHERE e.subscription_id = :subscriptionId
        """,
    )
    suspend fun getBySubscriptionId(subscriptionId: Long): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED'")
    suspend fun getAllCompleted(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' AND episode_id IN (:episodeIds)")
    suspend fun getCompletedByEpisodeIds(episodeIds: List<Long>): List<DownloadEntity>

    @Query("SELECT episode_id FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING')")
    fun observeActiveDownloadEpisodeIds(): Flow<List<Long>>

    @Query(
        """
        SELECT system_download_id FROM downloads
        WHERE status IN ('QUEUED', 'DOWNLOADING')
          AND system_download_id IS NOT NULL
        """,
    )
    suspend fun getActiveSystemDownloadIds(): List<Long>

    @Query("SELECT * FROM downloads WHERE system_download_id IN (:systemDownloadIds)")
    suspend fun getBySystemDownloadIds(systemDownloadIds: List<Long>): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(downloads: List<DownloadEntity>)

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

    @Query(
        """
        SELECT d.* FROM downloads d
        INNER JOIN episodes e ON d.episode_id = e.id
        WHERE d.status = 'COMPLETED'
          AND e.is_played = 1
        """,
    )
    suspend fun getAllPlayedCompletedDownloads(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE episode_id IN (:episodeIds)")
    suspend fun deleteByEpisodeIds(episodeIds: List<Long>)

    @Query("DELETE FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING') AND system_download_id IS NULL")
    suspend fun deleteOrphanedNullSystemDownloads(): Int
}
