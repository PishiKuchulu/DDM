package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.vertex.dm.core.database.entity.DownloadEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<DownloadEntity>): List<Long>

    @Update
    suspend fun update(entity: DownloadEntity)

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE id = :id")
    fun observeById(id: Long): Flow<DownloadEntity?>

    @Query("SELECT * FROM downloads WHERE is_deleted = 0 AND trashed_at IS NULL ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND trashed_at IS NULL
          AND status IN ('QUEUED', 'PREPARING', 'DOWNLOADING',
                         'WAITING_FOR_NETWORK', 'WAITING_FOR_WIFI',
                         'WAITING_FOR_STORAGE', 'WAITING_FOR_BATTERY', 'WAITING_FOR_SCHEDULE', 'PAUSED')
        ORDER BY CASE priority WHEN 'HIGH' THEN 3 WHEN 'NORMAL' THEN 2 ELSE 1 END DESC, queue_order ASC
        """
    )
    suspend fun getQueue(): List<DownloadEntity>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND trashed_at IS NULL
          AND status IN ('QUEUED', 'PREPARING', 'DOWNLOADING',
                         'WAITING_FOR_NETWORK', 'WAITING_FOR_WIFI',
                         'WAITING_FOR_STORAGE', 'WAITING_FOR_BATTERY', 'WAITING_FOR_SCHEDULE')
        ORDER BY CASE priority WHEN 'HIGH' THEN 3 WHEN 'NORMAL' THEN 2 ELSE 1 END DESC, queue_order ASC
        """
    )
    fun observeActiveOrWaiting(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0
          AND status IN ('PREPARING', 'DOWNLOADING')
        """
    )
    suspend fun getRunning(): List<DownloadEntity>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND status = 'COMPLETED'
        """
    )
    suspend fun getCompleted(): List<DownloadEntity>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND status = 'FAILED'
        """
    )
    suspend fun getFailed(): List<DownloadEntity>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND status = 'FAILED'
        """
    )
    fun observeFailed(): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND status = 'COMPLETED'
        ORDER BY completed_at DESC
        LIMIT :limit
        """
    )
    fun observeRecentCompleted(limit: Int): Flow<List<DownloadEntity>>

    @Query(
        """
        SELECT * FROM downloads
        WHERE is_deleted = 0 AND url = :url
          AND status NOT IN ('CANCELED', 'FAILED', 'CORRUPTED', 'EXPIRED')
        LIMIT 1
        """
    )
    suspend fun findActiveByUrl(url: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE is_deleted = 0 AND url = :url ORDER BY created_at DESC LIMIT 1")
    suspend fun findAnyByUrl(url: String): DownloadEntity?

    @Query("UPDATE downloads SET total_bytes = :bytes WHERE id = :id")
    suspend fun updateTotalBytes(id: Long, bytes: Long)

    @Query("UPDATE downloads SET status = :status, last_error = :error WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, error: String?)

    @Query("UPDATE downloads SET downloaded_bytes = :bytes WHERE id = :id")
    suspend fun updateDownloadedBytes(id: Long, bytes: Long)

    @Query("UPDATE downloads SET retry_count = retry_count + 1, last_error = :error WHERE id = :id")
    suspend fun incrementRetry(id: Long, error: String?)

    @Query("UPDATE downloads SET status = :status, retry_count = 0, started_at = :startedAt WHERE id = :id")
    suspend fun restartWith(id: Long, status: String, startedAt: Long)

    @Query(
        """
        UPDATE downloads
        SET total_bytes = :totalBytes, e_tag = :etag, last_modified = :lastModified,
            server_supports_range = :supportsRange, supports_resume = :supportsRange,
            mime_type = COALESCE(:mimeType, mime_type)
        WHERE id = :id
        """
    )
    suspend fun updateServerInfo(
        id: Long,
        totalBytes: Long,
        etag: String?,
        lastModified: String?,
        supportsRange: Boolean,
        mimeType: String?,
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status
        WHERE id IN (:ids)
        """
    )
    suspend fun updateStatusFor(ids: List<Long>, status: String)

    @Query("UPDATE downloads SET priority = :priority WHERE id = :id")
    suspend fun updatePriority(id: Long, priority: String)

    @Query("UPDATE downloads SET queue_order = :order WHERE id = :id")
    suspend fun updateQueueOrder(id: Long, order: Long)

    @Query("UPDATE downloads SET url = :url, last_error = NULL WHERE id = :id")
    suspend fun updateUrl(id: Long, url: String)

    @Query("UPDATE downloads SET speed_limit_bytes_per_sec = :limitBps WHERE id = :id")
    suspend fun updateSpeedLimit(id: Long, limitBps: Long)

    @Query("UPDATE downloads SET save_location_uri = :treeUri WHERE id = :id")
    suspend fun updateSaveLocation(id: Long, treeUri: String?)

    @Query("UPDATE downloads SET final_file_name = :fileName, display_name = :displayName WHERE id = :id")
    suspend fun updateFileName(id: Long, fileName: String, displayName: String)

    @Query("UPDATE downloads SET queue_id = :queueId WHERE id = :id")
    suspend fun updateQueueId(id: Long, queueId: Long)

    @Query("UPDATE downloads SET trashed_at = :trashedAt WHERE id = :id")
    suspend fun setTrashedAt(id: Long, trashedAt: Long?)

    @Query(
        """
        UPDATE downloads
        SET actual_checksum = :checksum
        WHERE id = :id
        """
    )
    suspend fun updateActualChecksum(id: Long, checksum: String)

    @Query("UPDATE downloads SET final_file_uri = :uri, completed_at = :completedAt WHERE id = :id")
    suspend fun completeDownload(id: Long, uri: String, completedAt: Long)

    @Query("UPDATE downloads SET archive_extracted = 1 WHERE id = :id")
    suspend fun markArchiveExtracted(id: Long)

    @Query("UPDATE downloads SET is_deleted = 1 WHERE id = :id")
    suspend fun markDeleted(id: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM downloads WHERE is_deleted = 1")
    suspend fun purgeDeleted()

    @Query("DELETE FROM downloads")
    suspend fun clearHistory()

    @Query("SELECT COUNT(*) FROM downloads WHERE is_deleted = 0")
    suspend fun count(): Int
}
