package com.freepodcast.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = SubscriptionEntity::class,
            parentColumns = ["id"],
            childColumns = ["subscription_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["subscription_id", "guid"], unique = true),
        Index(value = ["subscription_id", "published_at", "id"]),
        Index(value = ["subscription_id", "duration_ms", "id"]),
        Index(
            value = ["subscription_id", "is_played", "published_at", "id"],
            orders = [Index.Order.ASC, Index.Order.ASC, Index.Order.DESC, Index.Order.DESC],
        ),
        Index(value = ["is_played", "published_at", "id"]),
        Index(value = ["is_played", "last_played_at"]),
    ],
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "subscription_id")
    val subscriptionId: Long,

    @ColumnInfo(name = "guid")
    val guid: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "description_html")
    val descriptionHtml: String = "",

    @ColumnInfo(name = "audio_url")
    val audioUrl: String,

    @ColumnInfo(name = "mime_type")
    val mimeType: String = "audio/mpeg",

    @ColumnInfo(name = "duration_ms")
    val durationMs: Long = 0L,

    @ColumnInfo(name = "published_at")
    val publishedAt: Long = 0L,

    @ColumnInfo(name = "artwork_url")
    val artworkUrl: String? = null,

    @ColumnInfo(name = "chapters_url")
    val chaptersUrl: String? = null,

    @ColumnInfo(name = "playback_position_ms")
    val playbackPositionMs: Long = 0L,

    @ColumnInfo(name = "is_played")
    val isPlayed: Boolean = false,

    @ColumnInfo(name = "last_played_at")
    val lastPlayedAt: Long? = null,
)
