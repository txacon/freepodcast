package com.freepodcast.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.freepodcast.data.local.db.dao.BookmarkDao
import com.freepodcast.data.local.db.dao.DownloadDao
import com.freepodcast.data.local.db.dao.EpisodeDao
import com.freepodcast.data.local.db.dao.ListeningHistoryDao
import com.freepodcast.data.local.db.dao.PlaybackQueueDao
import com.freepodcast.data.local.db.dao.SubscriptionDao
import com.freepodcast.data.local.db.entity.BookmarkEntity
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import com.freepodcast.data.local.db.entity.PlaybackQueueEntity
import com.freepodcast.data.local.db.entity.SubscriptionEntity

@Database(
    entities = [
        SubscriptionEntity::class,
        EpisodeEntity::class,
        DownloadEntity::class,
        PlaybackQueueEntity::class,
        ListeningHistoryEntity::class,
        BookmarkEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FreePodcastDatabase : RoomDatabase() {

    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun downloadDao(): DownloadDao
    abstract fun playbackQueueDao(): PlaybackQueueDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun bookmarkDao(): BookmarkDao

    fun performMaintenance() {
        runCatching {
            openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            openHelper.writableDatabase.execSQL("PRAGMA optimize")
        }
    }

    companion object {
        private const val DB_NAME = "freepodcast.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN is_favorite INTEGER NOT NULL DEFAULT 0")
                db.execSQL("DROP INDEX IF EXISTS index_subscriptions_source_type")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_subscriptions_is_favorite ON subscriptions(is_favorite)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_subscriptions_source_type_is_favorite ON subscriptions(source_type, is_favorite)",
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_queue` (
                        `position` INTEGER NOT NULL,
                        `episode_id` INTEGER NOT NULL,
                        PRIMARY KEY(`position`),
                        FOREIGN KEY(`episode_id`) REFERENCES `episodes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_playback_queue_episode_id` ON `playback_queue` (`episode_id`)",
                )
                db.execSQL("DROP INDEX IF EXISTS `index_episodes_subscription_id_published_at`")
                db.execSQL("DROP INDEX IF EXISTS `index_episodes_is_played_published_at`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episodes_subscription_id_published_at_id` ON `episodes` (`subscription_id`, `published_at`, `id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episodes_subscription_id_duration_ms_id` ON `episodes` (`subscription_id`, `duration_ms`, `id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episodes_subscription_id_is_played_published_at_id` ON `episodes` (`subscription_id`, `is_played`, `published_at`, `id`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episodes_is_played_published_at_id` ON `episodes` (`is_played`, `published_at`, `id`)",
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN auto_download_new INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS listening_history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, item_key TEXT NOT NULL, is_live_radio INTEGER NOT NULL, episode_id INTEGER, subscription_id INTEGER, title TEXT NOT NULL, subtitle TEXT NOT NULL, stream_or_audio_url TEXT NOT NULL, artwork_url TEXT, played_at INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_listening_history_item_key ON listening_history (item_key)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_listening_history_played_at ON listening_history (played_at)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS bookmarks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, episode_id INTEGER NOT NULL, position_ms INTEGER NOT NULL, note TEXT NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(episode_id) REFERENCES episodes(id) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_bookmarks_episode_id_position_ms ON bookmarks (episode_id, position_ms)",
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN preferred_speed REAL")
                db.execSQL("ALTER TABLE episodes ADD COLUMN chapters_url TEXT")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN custom_order INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN is_private INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_subscriptions_custom_order_title ON subscriptions(custom_order, title)",
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN skip_intro_sec INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN skip_outro_sec INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_episodes_is_played_last_played_at ON episodes(is_played, last_played_at)",
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_subscriptions_source_type`")
                db.execSQL("DROP INDEX IF EXISTS `index_subscriptions_is_favorite`")
                db.execSQL("DROP INDEX IF EXISTS `index_episodes_subscription_id_is_played_published_at_id`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_episodes_subscription_id_is_played_published_at_id` ON `episodes` (`subscription_id` ASC, `is_played` ASC, `published_at` DESC, `id` DESC)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_status_system_download_id` ON `downloads` (`status`, `system_download_id`)",
                )
            }
        }

        @Volatile
        private var instance: FreePodcastDatabase? = null

        fun getInstance(context: Context): FreePodcastDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FreePodcastDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                    )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(
                        object : Callback() {
                            override fun onOpen(db: SupportSQLiteDatabase) {
                                super.onOpen(db)
                                runCatching {
                                    db.execSQL("PRAGMA temp_store = MEMORY")
                                    db.execSQL("PRAGMA cache_size = -2000")
                                }
                            }
                        },
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
