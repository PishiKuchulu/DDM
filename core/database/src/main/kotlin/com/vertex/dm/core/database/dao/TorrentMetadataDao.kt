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

    @Query("UPDATE torrent_metadata SET sequential_download = :enabled WHERE download_id = :downloadId")
    suspend fun setSequentialDownload(downloadId: Long, enabled: Boolean)

    @Query("UPDATE torrent_metadata SET resume_data_base64 = :resumeData WHERE download_id = :downloadId")
    suspend fun updateResumeData(downloadId: Long, resumeData: String?)

    @Query("UPDATE torrent_metadata SET metadata_state = :state, torrent_name = :name, total_size_bytes = :totalSize, file_count = :fileCount, piece_length_bytes = :pieceLength, piece_count = :pieceCount, is_private = :isPrivate WHERE download_id = :downloadId")
    suspend fun updateResolvedMetadata(
        downloadId: Long,
        state: String,
        name: String,
        totalSize: Long,
        fileCount: Int,
        pieceLength: Int,
        pieceCount: Int,
        isPrivate: Boolean,
    )

    @Query("UPDATE torrent_metadata SET trackers_json = :trackersJson WHERE download_id = :downloadId")
    suspend fun updateTrackers(downloadId: Long, trackersJson: String)

    @Query("DELETE FROM torrent_metadata WHERE download_id = :downloadId")
    suspend fun delete(downloadId: Long)
}
