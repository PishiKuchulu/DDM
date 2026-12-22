package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.vertex.dm.core.database.entity.DownloadHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadHistoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: DownloadHistoryEntity): Long

    @Update
    suspend fun update(entry: DownloadHistoryEntity)

    @Query("SELECT * FROM download_history WHERE trashed_at IS NULL ORDER BY completed_at DESC")
    fun observeAll(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE trashed_at IS NOT NULL ORDER BY trashed_at DESC")
    fun observeTrashed(): Flow<List<DownloadHistoryEntity>>

    @Query("SELECT * FROM download_history WHERE trashed_at IS NOT NULL AND trashed_at < :threshold")
    suspend fun getTrashedOlderThan(threshold: Long): List<DownloadHistoryEntity>

    @Query("UPDATE download_history SET trashed_at = :trashedAt, filePath = :filePath WHERE downloadId = :downloadId")
    suspend fun updateTrashState(downloadId: Long, trashedAt: Long?, filePath: String)

    @Query("UPDATE download_history SET fileName = :fileName, filePath = :filePath WHERE downloadId = :downloadId")
    suspend fun updateFileIdentity(downloadId: Long, fileName: String, filePath: String)

    @Query("SELECT * FROM download_history WHERE downloadId = :downloadId LIMIT 1")
    suspend fun getByDownloadId(downloadId: Long): DownloadHistoryEntity?

    @Query("UPDATE download_history SET opened_at = :openedAt WHERE downloadId = :downloadId")
    suspend fun markOpened(downloadId: Long, openedAt: Long)

    @Query("UPDATE download_history SET favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("DELETE FROM download_history WHERE downloadId IN (:downloadIds)")
    suspend fun deleteFor(downloadIds: List<Long>)

    @Query("DELETE FROM download_history")
    suspend fun clear()

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM download_history")
    suspend fun totalBytes(): Long

    @Query("SELECT * FROM download_history")
    suspend fun getAll(): List<DownloadHistoryEntity>

    @Query("DELETE FROM download_history WHERE completed_at < :threshold")
    suspend fun deleteOlderThan(threshold: Long)

    @Query("DELETE FROM download_history WHERE downloadId = :downloadId")
    suspend fun deleteForDownload(downloadId: Long)
}
