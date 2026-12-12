package com.freepodcast.data.local.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.freepodcast.data.local.db.entity.ListeningHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ListeningHistoryDao {

    @Query("SELECT * FROM listening_history ORDER BY played_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<ListeningHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ListeningHistoryEntity): Long

    @Query("DELETE FROM listening_history WHERE id NOT IN (SELECT id FROM listening_history ORDER BY played_at DESC LIMIT :maxRows)")
    suspend fun pruneOld(maxRows: Int = 100)

    @Query("DELETE FROM listening_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM listening_history WHERE subscription_id = :subscriptionId")
    suspend fun deleteBySubscriptionId(subscriptionId: Long)

    @Query("DELETE FROM listening_history")
    suspend fun clearAll()
}
