package com.vertex.dm.core.data.repository

import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentMetadata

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
}
