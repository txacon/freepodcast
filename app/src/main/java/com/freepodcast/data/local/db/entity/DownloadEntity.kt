package com.freepodcast.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
}

@Entity(
    tableName = "downloads",
    foreignKeys = [
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["id"],
            childColumns = ["episode_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["status", "downloaded_at"]),
        Index(value = ["system_download_id"]),
        Index(value = ["status", "system_download_id"]),
    ],
)
data class DownloadEntity(
    @PrimaryKey
    @ColumnInfo(name = "episode_id")
    val episodeId: Long,

    @ColumnInfo(name = "system_download_id")
    val systemDownloadId: Long? = null,

    @ColumnInfo(name = "local_file_uri")
    val localFileUri: String? = null,

    @ColumnInfo(name = "status")
    val status: DownloadStatus = DownloadStatus.QUEUED,

    @ColumnInfo(name = "bytes_total")
    val bytesTotal: Long = 0L,

    @ColumnInfo(name = "bytes_downloaded")
    val bytesDownloaded: Long = 0L,

    @ColumnInfo(name = "downloaded_at")
    val downloadedAt: Long? = null,
)
