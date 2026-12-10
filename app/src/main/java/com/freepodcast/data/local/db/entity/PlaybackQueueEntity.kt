package com.freepodcast.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "playback_queue",
    foreignKeys = [
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["id"],
            childColumns = ["episode_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["episode_id"], unique = true),
    ],
)
data class PlaybackQueueEntity(
    @PrimaryKey
    val position: Int,

    @ColumnInfo(name = "episode_id")
    val episodeId: Long,
)
