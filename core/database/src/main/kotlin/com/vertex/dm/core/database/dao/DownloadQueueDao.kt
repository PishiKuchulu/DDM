package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.vertex.dm.core.database.entity.DownloadQueueEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadQueueDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(queue: DownloadQueueEntity): Long

    @Update
    suspend fun update(queue: DownloadQueueEntity)

    @Query("SELECT * FROM download_queues ORDER BY is_default DESC, id ASC")
    fun observeAll(): Flow<List<DownloadQueueEntity>>

    @Query("SELECT * FROM download_queues ORDER BY is_default DESC, id ASC")
    suspend fun getAll(): List<DownloadQueueEntity>

    @Query("SELECT * FROM download_queues WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadQueueEntity?

    @Query("DELETE FROM download_queues WHERE id = :id AND is_default = 0")
    suspend fun delete(id: Long)
}
