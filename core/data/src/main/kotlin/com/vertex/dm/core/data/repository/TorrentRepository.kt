package com.vertex.dm.core.data.repository

import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentFileDescriptor
import com.vertex.dm.core.torrent.model.TorrentFileSelection
import com.vertex.dm.core.torrent.model.TorrentMetadata
import kotlinx.coroutines.flow.Flow

interface TorrentRepository {
    suspend fun addLocalTorrent(
        metadata: TorrentMetadata,
        sourceUri: String?,
        saveLocationTreeUri: String?,
    ): Long

    suspend fun addMagnet(
        magnet: MagnetDescriptor,
        saveLocationTreeUri: String?,
    ): Long

    suspend fun getTorrentMetadata(downloadId: Long): TorrentMetadataEntity?

    fun observeTorrentMetadata(downloadId: Long): Flow<TorrentMetadataEntity?>

    suspend fun getTorrentFiles(downloadId: Long): List<TorrentFileDescriptor>

    /** Persists the file list once magnet metadata arrives. */
    suspend fun updateTorrentMetadataFiles(downloadId: Long, metadata: TorrentMetadata)

    suspend fun getFileSelections(downloadId: Long): List<TorrentFileSelection>

    suspend fun updateFileSelection(downloadId: Long, selections: List<TorrentFileSelection>)

    suspend fun getExtraTrackers(downloadId: Long): List<String>

    /** Validates and persists a manually added tracker URL. */
    suspend fun addExtraTracker(downloadId: Long, url: String): Result<Unit>

    /** Removes a manually added tracker URL from the persisted list. */
    suspend fun removeExtraTracker(downloadId: Long, url: String): Result<Unit>

    suspend fun setSeedEnabled(downloadId: Long, enabled: Boolean)

    suspend fun setSeedLimits(downloadId: Long, ratioLimit: Float, timeLimitMinutes: Long)
}
