package com.vertex.dm.core.data.repository

import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentMetadata
import kotlinx.coroutines.flow.Flow

interface TorrentRepository {
    suspend fun addLocalTorrent(
        metadata: TorrentMetadata,
        sourceUri: String?,
        saveLocationTreeUri: String?,
        selectedFileIndices: Set<Int>? = null,
    ): Long

    suspend fun addMagnet(
        magnet: MagnetDescriptor,
        saveLocationTreeUri: String?,
    ): Long

    fun observeMetadata(downloadId: Long): Flow<TorrentMetadataEntity?> = kotlinx.coroutines.flow.flowOf(null)
    fun observeFiles(downloadId: Long): Flow<List<TorrentFileEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())
}
