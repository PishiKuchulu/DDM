package com.vertex.dm.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TorrentMetadataDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TorrentMetadataEntity)

    @Query("SELECT * FROM torrent_metadata WHERE download_id = :downloadId")
    suspend fun getByDownloadId(downloadId: Long): TorrentMetadataEntity?

    @Query("SELECT * FROM torrent_metadata WHERE download_id = :downloadId")
    fun observeByDownloadId(downloadId: Long): Flow<TorrentMetadataEntity?>

    @Query("SELECT * FROM torrent_metadata WHERE info_hash_v1 = :infoHashV1 OR info_hash_v2 = :infoHashV2 LIMIT 1")
    suspend fun findByInfoHashes(infoHashV1: String?, infoHashV2: String?): TorrentMetadataEntity?

    @Query("DELETE FROM torrent_metadata WHERE download_id = :downloadId")
    suspend fun delete(downloadId: Long)
}
