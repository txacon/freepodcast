package com.freepodcast.data.local.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType {
    PODCAST,
    RADIO,
    AUDIOBOOK,
}

@Entity(
    tableName = "subscriptions",
    indices = [
        Index(value = ["feed_url"], unique = true),
        Index(value = ["source_type", "is_favorite"]),
        Index(value = ["title"]),
        Index(value = ["auto_cleanup_played"]),
        Index(value = ["is_favorite"]),
        Index(value = ["custom_order", "title"]),
    ],
)
data class SubscriptionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    @ColumnInfo(name = "source_type")
    val sourceType: SourceType,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "author")
    val author: String = "",

    @ColumnInfo(name = "description")
    val description: String = "",

    /**
     * RSS URL for [SourceType.PODCAST] or canonical stream/station URL for [SourceType.RADIO].
     */
    @ColumnInfo(name = "feed_url")
    val feedUrl: String,

    /**
     * Direct audio stream URL (MP3/AAC/HLS/Icecast) when [sourceType] == [SourceType.RADIO].
     */
    @ColumnInfo(name = "stream_url")
    val streamUrl: String? = null,

    @ColumnInfo(name = "artwork_url")
    val artworkUrl: String? = null,

    @ColumnInfo(name = "website_url")
    val websiteUrl: String? = null,

    /**
     * HTTP ETag / Last-Modified cached to skip unchanged RSS payloads (HTTP 304) and save battery.
     */
    @ColumnInfo(name = "http_etag")
    val httpEtag: String? = null,

    @ColumnInfo(name = "http_last_modified")
    val httpLastModified: String? = null,

    @ColumnInfo(name = "last_synced_at")
    val lastSyncedAt: Long = 0L,

    @ColumnInfo(name = "auto_cleanup_played")
    val autoCleanupPlayed: Boolean = true,

    @ColumnInfo(name = "auto_download_new", defaultValue = "0")
    val autoDownloadNew: Boolean = false,

    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,

    @ColumnInfo(name = "preferred_speed")
    val preferredSpeed: Float? = null,

    @ColumnInfo(name = "custom_order", defaultValue = "0")
    val customOrder: Int = 0,

    @ColumnInfo(name = "is_private", defaultValue = "0")
    val isPrivate: Boolean = false,

    @ColumnInfo(name = "skip_intro_sec", defaultValue = "0")
    val skipIntroSec: Int = 0,

    @ColumnInfo(name = "skip_outro_sec", defaultValue = "0")
    val skipOutroSec: Int = 0,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
)
