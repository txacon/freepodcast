package com.freepodcast.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.freepodcast.data.local.db.dao.DownloadDao
import com.freepodcast.data.local.db.dao.EpisodeDao
import com.freepodcast.data.local.db.dao.PlaybackQueueDao
import com.freepodcast.data.local.db.dao.SubscriptionDao
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.PlaybackQueueEntity
import com.freepodcast.data.local.db.entity.SubscriptionEntity

@Database(
    entities = [
        SubscriptionEntity::class,
        EpisodeEntity::class,
        DownloadEntity::class,
        PlaybackQueueEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FreePodcastDatabase : RoomDatabase() {

    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun downloadDao(): DownloadDao
    abstract fun playbackQueueDao(): PlaybackQueueDao

    companion object {
        private const val DB_NAME = "freepodcast.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN is_favorite INTEGER NOT NULL DEFAULT 0")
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

        @Volatile
        private var instance: FreePodcastDatabase? = null

        fun getInstance(context: Context): FreePodcastDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FreePodcastDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
