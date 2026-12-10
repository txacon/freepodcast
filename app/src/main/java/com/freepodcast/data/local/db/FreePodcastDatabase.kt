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
import com.freepodcast.data.local.db.dao.SubscriptionDao
import com.freepodcast.data.local.db.entity.DownloadEntity
import com.freepodcast.data.local.db.entity.EpisodeEntity
import com.freepodcast.data.local.db.entity.SubscriptionEntity

@Database(
    entities = [
        SubscriptionEntity::class,
        EpisodeEntity::class,
        DownloadEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FreePodcastDatabase : RoomDatabase() {

    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun downloadDao(): DownloadDao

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

        @Volatile
        private var instance: FreePodcastDatabase? = null

        fun getInstance(context: Context): FreePodcastDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FreePodcastDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
