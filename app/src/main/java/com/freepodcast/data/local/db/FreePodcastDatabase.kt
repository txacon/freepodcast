package com.freepodcast.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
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
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class FreePodcastDatabase : RoomDatabase() {

    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        private const val DB_NAME = "freepodcast.db"

        @Volatile
        private var instance: FreePodcastDatabase? = null

        fun getInstance(context: Context): FreePodcastDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FreePodcastDatabase::class.java,
                    DB_NAME,
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
