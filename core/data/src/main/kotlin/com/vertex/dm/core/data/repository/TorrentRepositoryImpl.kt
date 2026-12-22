package com.vertex.dm.core.data.repository

import androidx.room.withTransaction
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.TorrentFileDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentMetadata
import com.vertex.dm.core.torrent.model.TorrentMetadataState
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import javax.inject.Inject

class TorrentRepositoryImpl @Inject constructor(
    private val database: VertexDatabase,
    private val downloadDao: DownloadDao,
    private val torrentMetadataDao: TorrentMetadataDao,
    private val torrentFileDao: TorrentFileDao,
) : TorrentRepository {

    override suspend fun addLocalTorrent(
        metadata: TorrentMetadata,
        sourceUri: String?,
        saveLocationTreeUri: String?,
        selectedFileIndices: Set<Int>?,
    ): Long {
        require(metadata.infoHashV1 != null || metadata.infoHashV2 != null)
        require(metadata.totalSizeBytes >= 0)
        val existing = torrentMetadataDao.findByInfoHashes(metadata.infoHashV1, metadata.infoHashV2)
        require(existing == null) { "A torrent with the same info-hash already exists" }

        val now = System.currentTimeMillis()
        return database.withTransaction {
            val fileName = safeDisplayName(metadata.name)
            val id = downloadDao.insert(
                baseEntity(
                    now = now,
                    url = sourceUri ?: "torrent://${metadata.infoHashV1 ?: metadata.infoHashV2!!}",
                    fileName = fileName,
                    saveLocationTreeUri = saveLocationTreeUri,
                ),
            )
            torrentMetadataDao.upsert(metadata.toEntity(id, sourceUri))
            if (metadata.files.isNotEmpty()) {
                torrentFileDao.insertAll(
                    metadata.files.map { f ->
                        val selected = selectedFileIndices == null || f.index in selectedFileIndices
                        TorrentFileEntity(
                            downloadId = id,
                            fileIndex = f.index,
                            path = f.path,
                            sizeBytes = f.sizeBytes,
                            priority = if (selected) TorrentFileEntity.PRIORITY_NORMAL else TorrentFileEntity.PRIORITY_IGNORE,
                            selected = selected,
                        )
                    },
                )
            }
            id
        }
    }

    override fun observeMetadata(downloadId: Long): Flow<TorrentMetadataEntity?> =
        torrentMetadataDao.observeByDownloadId(downloadId)

    override fun observeFiles(downloadId: Long): Flow<List<TorrentFileEntity>> =
        torrentFileDao.observeForDownload(downloadId)

    override suspend fun addMagnet(
        magnet: MagnetDescriptor,
        saveLocationTreeUri: String?,
    ): Long {
        val existing = torrentMetadataDao.findByInfoHashes(magnet.infoHashV1, magnet.infoHashV2)
        require(existing == null) { "A torrent with the same info-hash already exists" }
        val now = System.currentTimeMillis()
        return database.withTransaction {
            val hash = magnet.infoHashV1 ?: magnet.infoHashV2 ?: error("Magnet has no supported info-hash")
            val fileName = safeDisplayName(magnet.displayName ?: "torrent-$hash")
            val id = downloadDao.insert(
                baseEntity(
                    now = now,
                    url = magnet.originalUri,
                    fileName = fileName,
                    saveLocationTreeUri = saveLocationTreeUri,
                ),
            )
            torrentMetadataDao.upsert(
                TorrentMetadataEntity(
                    downloadId = id,
                    infoHashV1 = magnet.infoHashV1,
                    infoHashV2 = magnet.infoHashV2,
                    metadataState = TorrentMetadataState.FETCHING_METADATA.name,
                    torrentName = fileName,
                    totalSizeBytes = -1L,
                    fileCount = 0,
                    pieceLengthBytes = 0,
                    pieceCount = 0,
                    isPrivate = false,
                    trackersJson = JSONArray(magnet.trackers).toString(),
                    sourceUri = magnet.originalUri,
                ),
            )
            id
        }
    }

    private fun baseEntity(
        now: Long,
        url: String,
        fileName: String,
        saveLocationTreeUri: String?,
    ) = DownloadEntity(
        url = url,
        kind = DownloadKind.TORRENT.name,
        finalFileName = fileName,
        displayName = fileName,
        mimeType = "application/x-bittorrent",
        category = DownloadCategory.OTHER.name,
        status = DownloadStatus.PAUSED.name,
        priority = DownloadPriority.NORMAL.name,
        saveLocationUri = saveLocationTreeUri,
        finalFileUri = null,
        totalBytes = -1L,
        downloadedBytes = 0L,
        createdAt = now,
        startedAt = null,
        completedAt = null,
        lastError = null,
        retryCount = 0,
        maxRetries = 3,
        connectionCount = 4,
        speedLimitBytesPerSec = 0L,
        headersJson = null,
        userAgent = null,
        referrer = null,
        networkPolicy = NetworkPolicy.ANY.name,
        requiresCharging = false,
        requiresUnmeteredNetwork = false,
        checksumAlgorithm = null,
        expectedChecksum = null,
        actualChecksum = null,
        supportsResume = true,
        serverSupportsRange = false,
        eTag = null,
        lastModified = null,
        autoResumeEnabled = true,
        conflictPolicy = null,
        isHidden = false,
        isDeleted = false,
        queueOrder = now,
        errorLog = null,
        archiveExtracted = false,
    )

    private fun TorrentMetadata.toEntity(id: Long, sourceUri: String?) = TorrentMetadataEntity(
        downloadId = id,
        infoHashV1 = infoHashV1,
        infoHashV2 = infoHashV2,
        metadataState = TorrentMetadataState.READY.name,
        torrentName = safeDisplayName(name),
        totalSizeBytes = totalSizeBytes,
        fileCount = fileCount,
        pieceLengthBytes = pieceLengthBytes,
        pieceCount = pieceCount,
        isPrivate = isPrivate,
        trackersJson = JSONArray(trackers).toString(),
        sourceUri = sourceUri,
    )

    internal fun safeDisplayName(raw: String): String {
        val sanitized = raw.trim()
            .replace(Regex("[\\x00-\\x1F\\x7F\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\.{2,}"), "_")
            .trim('.', ' ')
            .take(255)
        return if (sanitized.isBlank() || sanitized == "." || sanitized == "..") "torrent" else sanitized
    }
}
