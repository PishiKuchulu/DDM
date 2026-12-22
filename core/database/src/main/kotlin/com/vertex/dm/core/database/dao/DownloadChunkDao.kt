package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadChunkDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chunks: List<DownloadChunkEntity>)

    @Update
    suspend fun updateAll(chunks: List<DownloadChunkEntity>)

    @Query("SELECT * FROM download_chunks WHERE downloadId = :downloadId ORDER BY chunk_index ASC")
    suspend fun getByDownloadId(downloadId: Long): List<DownloadChunkEntity>

    @Query("SELECT * FROM download_chunks WHERE downloadId = :downloadId ORDER BY chunk_index ASC")
    fun observeByDownloadId(downloadId: Long): Flow<List<DownloadChunkEntity>>

    @Query("DELETE FROM download_chunks WHERE downloadId = :downloadId")
    suspend fun deleteForDownload(downloadId: Long)

    @Query("SELECT downloadId FROM download_chunks GROUP BY downloadId")
    suspend fun downloadIdsWithChunks(): List<Long>
}
