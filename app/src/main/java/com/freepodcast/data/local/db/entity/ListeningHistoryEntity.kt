package com.freepodcast.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "listening_history",
    indices = [
        Index(value = ["item_key"], unique = true),
        Index(value = ["played_at"]),
    ],
)
data class ListeningHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "item_key")
    val itemKey: String,

    @ColumnInfo(name = "is_live_radio")
    val isLiveRadio: Boolean,

    @ColumnInfo(name = "episode_id")
    val episodeId: Long? = null,

    @ColumnInfo(name = "subscription_id")
    val subscriptionId: Long? = null,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "subtitle")
    val subtitle: String = "",

    @ColumnInfo(name = "stream_or_audio_url")
    val streamOrAudioUrl: String,

    @ColumnInfo(name = "artwork_url")
    val artworkUrl: String? = null,

    @ColumnInfo(name = "played_at")
    val playedAt: Long = System.currentTimeMillis(),
)
