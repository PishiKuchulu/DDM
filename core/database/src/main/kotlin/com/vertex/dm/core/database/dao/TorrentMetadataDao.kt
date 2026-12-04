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

    @Query("UPDATE torrent_metadata SET file_selection_json = :selectionJson WHERE download_id = :downloadId")
    suspend fun updateFileSelection(downloadId: Long, selectionJson: String?)

    @Query("UPDATE torrent_metadata SET extra_trackers_json = :trackersJson WHERE download_id = :downloadId")
    suspend fun updateExtraTrackers(downloadId: Long, trackersJson: String)

    @Query("UPDATE torrent_metadata SET files_json = :filesJson, file_count = :fileCount, total_size_bytes = :totalSizeBytes, torrent_name = :torrentName, metadata_state = :metadataState WHERE download_id = :downloadId")
    suspend fun updateMetadataFiles(
        downloadId: Long,
        filesJson: String,
        fileCount: Int,
        totalSizeBytes: Long,
        torrentName: String,
        metadataState: String,
    )

    @Query("UPDATE torrent_metadata SET seed_enabled = :enabled WHERE download_id = :downloadId")
    suspend fun updateSeedEnabled(downloadId: Long, enabled: Boolean)

    @Query("UPDATE torrent_metadata SET seed_enabled = :enabled, seed_explicit = 1 WHERE download_id = :downloadId")
    suspend fun updateSeedEnabledExplicit(downloadId: Long, enabled: Boolean)

    @Query("UPDATE torrent_metadata SET seed_ratio_limit = :ratioLimit, seed_time_limit_minutes = :timeLimitMinutes WHERE download_id = :downloadId")
    suspend fun updateSeedLimits(downloadId: Long, ratioLimit: Float, timeLimitMinutes: Long)

    @Query("DELETE FROM torrent_metadata WHERE download_id = :downloadId")
    suspend fun delete(downloadId: Long)
}
