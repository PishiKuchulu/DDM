package com.vertex.dm.core.data.repository

import androidx.room.withTransaction
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentFileDescriptor
import com.vertex.dm.core.torrent.model.TorrentFileSelection
import com.vertex.dm.core.torrent.model.TorrentMetadata
import com.vertex.dm.core.torrent.model.TorrentMetadataJson
import com.vertex.dm.core.torrent.model.TorrentMetadataState
import com.vertex.dm.core.torrent.validation.TorrentValidation
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import javax.inject.Inject

class TorrentRepositoryImpl @Inject constructor(
    private val database: VertexDatabase,
    private val downloadDao: DownloadDao,
    private val torrentMetadataDao: TorrentMetadataDao,
) : TorrentRepository {

    override suspend fun addLocalTorrent(
        metadata: TorrentMetadata,
        sourceUri: String?,
        saveLocationTreeUri: String?,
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
            id
        }
    }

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

    override suspend fun getTorrentFiles(downloadId: Long): List<TorrentFileDescriptor> =
        torrentMetadataDao.getByDownloadId(downloadId)?.filesJson
            ?.let { TorrentMetadataJson.filesFromJson(it) }
            ?: emptyList()

    override suspend fun getTorrentMetadata(downloadId: Long): TorrentMetadataEntity? =
        torrentMetadataDao.getByDownloadId(downloadId)

    override fun observeTorrentMetadata(downloadId: Long): Flow<TorrentMetadataEntity?> =
        torrentMetadataDao.observeByDownloadId(downloadId)

    override suspend fun updateTorrentMetadataFiles(downloadId: Long, metadata: TorrentMetadata) {
        torrentMetadataDao.updateMetadataFiles(
            downloadId = downloadId,
            filesJson = TorrentMetadataJson.filesToJson(metadata.files),
            fileCount = metadata.fileCount,
            totalSizeBytes = metadata.totalSizeBytes,
            torrentName = safeDisplayName(metadata.name),
            metadataState = TorrentMetadataState.READY.name,
        )
    }

    override suspend fun getFileSelections(downloadId: Long): List<TorrentFileSelection> =
        torrentMetadataDao.getByDownloadId(downloadId)?.fileSelectionJson
            ?.let { TorrentMetadataJson.selectionsFromJson(it) }
            ?: emptyList()

    override suspend fun updateFileSelection(downloadId: Long, selections: List<TorrentFileSelection>) {
        val valid = selections.filter { it.index >= 0 }.distinctBy { it.index }
        torrentMetadataDao.updateFileSelection(downloadId, TorrentMetadataJson.selectionsToJson(valid))
    }

    override suspend fun getExtraTrackers(downloadId: Long): List<String> =
        torrentMetadataDao.getByDownloadId(downloadId)
            ?.let { TorrentMetadataJson.trackersFromJson(it.extraTrackersJson) }
            ?: emptyList()

    override suspend fun addExtraTracker(downloadId: Long, url: String): Result<Unit> = runCatching {
        TorrentValidation.validateTrackerUrl(url).getOrThrow()
        val entity = torrentMetadataDao.getByDownloadId(downloadId)
            ?: throw IllegalStateException("Torrent metadata not found")
        val current = TorrentMetadataJson.trackersFromJson(entity.extraTrackersJson)
        val normalized = url.trim()
        if (current.none { it.equals(normalized, ignoreCase = true) }) {
            torrentMetadataDao.updateExtraTrackers(downloadId, TorrentMetadataJson.trackersToJson(current + normalized))
        }
    }

    override suspend fun removeExtraTracker(downloadId: Long, url: String): Result<Unit> = runCatching {
        val entity = torrentMetadataDao.getByDownloadId(downloadId)
            ?: throw IllegalStateException("Torrent metadata not found")
        val current = TorrentMetadataJson.trackersFromJson(entity.extraTrackersJson)
        val normalized = url.trim()
        val remaining = current.filter { !it.equals(normalized, ignoreCase = true) }
        if (remaining.size == current.size) {
            throw IllegalArgumentException("Tracker is not in the stored list")
        }
        torrentMetadataDao.updateExtraTrackers(downloadId, TorrentMetadataJson.trackersToJson(remaining))
    }

    override suspend fun setSeedEnabled(downloadId: Long, enabled: Boolean) {
        torrentMetadataDao.updateSeedEnabledExplicit(downloadId, enabled)
    }

    override suspend fun setSeedLimits(downloadId: Long, ratioLimit: Float, timeLimitMinutes: Long) {
        TorrentValidation.validateSeedRatio(ratioLimit).getOrThrow()
        TorrentValidation.validateSeedTimeMinutes(timeLimitMinutes).getOrThrow()
        torrentMetadataDao.updateSeedLimits(downloadId, ratioLimit, timeLimitMinutes)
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
        filesJson = TorrentMetadataJson.filesToJson(files),
    )

    private fun safeDisplayName(raw: String): String {
        val sanitized = raw.trim().replace(Regex("[\\x00-\\x1F\\x7F\\\\/:*?\"<>|]"), "_")
        return sanitized.take(255).ifBlank { "torrent" }
    }
}
