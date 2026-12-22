package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vertex.dm.core.database.entity.TorrentFileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TorrentFileDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(files: List<TorrentFileEntity>)

    @Query("SELECT * FROM torrent_files WHERE download_id = :downloadId ORDER BY file_index ASC")
    fun observeForDownload(downloadId: Long): Flow<List<TorrentFileEntity>>

    @Query("SELECT * FROM torrent_files WHERE download_id = :downloadId ORDER BY file_index ASC")
    suspend fun getForDownload(downloadId: Long): List<TorrentFileEntity>

    @Query("UPDATE torrent_files SET selected = :selected, priority = :priority WHERE download_id = :downloadId AND file_index = :fileIndex")
    suspend fun updateSelection(downloadId: Long, fileIndex: Int, selected: Boolean, priority: Int)

    @Query("UPDATE torrent_files SET renamed_path = :renamedPath WHERE download_id = :downloadId AND file_index = :fileIndex")
    suspend fun updateRenamedPath(downloadId: Long, fileIndex: Int, renamedPath: String?)

    @Query("DELETE FROM torrent_files WHERE download_id = :downloadId")
    suspend fun deleteForDownload(downloadId: Long)
}
