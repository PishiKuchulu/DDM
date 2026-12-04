package com.vertex.dm.core.data.repository

import android.content.Context
import android.net.Uri
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.core.storage.FileNameParser
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.core.torrent.model.TorrentFileSelection
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val historyDao: DownloadHistoryDao,
    private val engine: DownloadEngine,
    private val torrentRepository: TorrentRepository,
    private val serviceController: DownloadServiceController,
) : DownloadRepository {

    override fun observeDownloads(): Flow<List<Download>> =
        combine(
            downloadDao.observeAll(),
            engine.progress,
        ) { entities, live ->
            entities.map { it.toDomain(live[it.id]) }
        }

    override fun observeDownload(id: Long): Flow<Download?> =
        combine(
            downloadDao.observeById(id),
            engine.progress,
        ) { entity, live ->
            entity?.toDomain(live[id])
        }

    override fun observeRecentCompleted(limit: Int): Flow<List<Download>> =
        combine(
            downloadDao.observeRecentCompleted(limit),
            engine.progress,
        ) { entities, live ->
            entities.map { it.toDomain(live[it.id]) }
        }

    override fun observeFailed(): Flow<List<Download>> =
        combine(
            downloadDao.observeFailed(),
            engine.progress,
        ) { entities, live ->
            entities.map { it.toDomain(live[it.id]) }
        }

    override suspend fun add(request: AddDownloadRequest): Long {
        val url = UrlValidator.normalize(request.url)
            ?: throw com.vertex.dm.core.common.errors.VertexError.InvalidUrl(request.url)
        // A one-sided checksum (algorithm without value, or value without
        // algorithm) is silently skipped at assembly time; reject it here so
        // the user finds out at add time instead of after a full download.
        val hasAlgorithm = !request.checksumAlgorithm.isNullOrBlank()
        val hasExpected = !request.expectedChecksum.isNullOrBlank()
        require(hasAlgorithm == hasExpected) {
            "Checksum requires both an algorithm and an expected value; got algorithm=$hasAlgorithm, value=$hasExpected"
        }

        val headersJson = request.headers.takeIf { it.isNotEmpty() }
            ?.let { JSONObject(it as Map<*, *>).toString() }

        // Defensive sanitization: even callers that bypass AddDownloadUseCase
        // (bulk import, browser interception) must never persist hostile names.
        val safeName = FileNameParser.sanitize(
            request.fileName ?: UrlValidator.lastPathSegment(url) ?: "download",
        )

        val now = System.currentTimeMillis()
        val entity = DownloadEntity(
            url = url,
            kind = (request.kind ?: DownloadKind.DIRECT).name,
            finalFileName = safeName,
            displayName = safeName,
            mimeType = request.mimeType,
            category = request.category?.name ?: DownloadCategory.OTHER.name,
            status = if (request.autoStart) DownloadStatus.QUEUED.name else DownloadStatus.PAUSED.name,
            priority = request.priority.name,
            saveLocationUri = request.saveLocationTreeUri,
            finalFileUri = null,
            totalBytes = -1,
            downloadedBytes = 0,
            createdAt = now,
            startedAt = null,
            completedAt = null,
            lastError = null,
            retryCount = 0,
            maxRetries = 3,
            connectionCount = request.connections.coerceIn(1, 16),
            speedLimitBytesPerSec = request.speedLimitBps,
            headersJson = headersJson,
            userAgent = request.userAgent,
            referrer = request.referrer,
            networkPolicy = NetworkPolicy.ANY.name,
            requiresCharging = request.requiresCharging,
            requiresUnmeteredNetwork = request.requiresUnmeteredNetwork,
            checksumAlgorithm = request.checksumAlgorithm,
            expectedChecksum = request.expectedChecksum,
            actualChecksum = null,
            supportsResume = false,
            serverSupportsRange = false,
            eTag = null,
            lastModified = request.lastModified,
            autoResumeEnabled = true,
            conflictPolicy = request.conflictPolicy?.name,
            isHidden = false,
            isDeleted = false,
            queueOrder = now,
            errorLog = null,
            archiveExtracted = false,
        )
        val id = downloadDao.insertPurgingSoftDeleted(entity)
        if (request.autoStart) {
            serviceController.ensureServiceRunning()
            engine.enqueue(id)
        }
        return id
    }

    override suspend fun pause(id: Long) {
        serviceController.ensureServiceRunning()
        engine.pause(id)
    }

    override suspend fun resume(id: Long) {
        serviceController.ensureServiceRunning()
        engine.resume(id)
    }

    override suspend fun cancel(id: Long) {
        serviceController.ensureServiceRunning()
        engine.cancel(id)
    }

    override suspend fun restart(id: Long) {
        serviceController.ensureServiceRunning()
        engine.restart(id)
    }

    override suspend fun retry(id: Long) {
        serviceController.ensureServiceRunning()
        engine.retry(id)
    }

    override suspend fun pauseAll() {
        serviceController.ensureServiceRunning()
        engine.pauseAll()
    }

    override suspend fun resumeAll() {
        serviceController.ensureServiceRunning()
        engine.resumeAll()
    }

    override suspend fun retryAllFailed() {
        serviceController.ensureServiceRunning()
        engine.retryAllFailed()
    }

    override suspend fun remove(id: Long, deleteFile: Boolean) {
        if (deleteFile) {
            deleteCompletedFile(id)
        }
        engine.cancel(id)
        historyDao.deleteFor(listOf(id))
        downloadDao.delete(id)
    }

    override suspend fun setPriority(id: Long, priority: DownloadPriority) {
        downloadDao.updatePriority(id, priority.name)
    }

    override suspend fun setSpeedLimit(id: Long, bps: Long) {
        // No service start here: changing a limit must not wake the service
        // for a paused download. The engine persists the value and retunes
        // the live limiter when a handle exists.
        engine.setSpeedLimit(id, bps.coerceAtLeast(0))
    }

    override suspend fun setSeedEnabled(id: Long, enabled: Boolean) {
        torrentRepository.setSeedEnabled(id, enabled)
        engine.setSeedEnabled(id)
    }

    override suspend fun setSeedLimits(id: Long, ratioLimit: Float, timeLimitMinutes: Long) {
        torrentRepository.setSeedLimits(id, ratioLimit, timeLimitMinutes)
        engine.setSeedLimits(id)
    }

    override suspend fun setTorrentFileSelection(id: Long, selections: List<TorrentFileSelection>) {
        torrentRepository.updateFileSelection(id, selections)
        engine.applyFileSelection(id, selections)
    }

    override suspend fun addTorrentTracker(id: Long, url: String): Result<Unit> = runCatching {
        torrentRepository.addExtraTracker(id, url).getOrThrow()
        // Live apply is best effort: an inactive torrent picks the tracker
        // up on its next run via the persisted list.
        engine.addTrackerLive(id, url)
    }

    override suspend fun removeTorrentTracker(id: Long, url: String): Result<Unit> = runCatching {
        torrentRepository.removeExtraTracker(id, url).getOrThrow()
        // Live removal is best effort, mirroring the add path.
        engine.removeTrackerLive(id, url)
    }

    override fun observeSeedSnapshot(id: Long): Flow<TorrentEngine.SeedSnapshot?> =
        engine.seeding.map { it[id] }

    override suspend fun torrentFileProgress(id: Long): List<TorrentEngine.FileProgress> =
        engine.torrentFileProgress(id)

    override suspend fun moveInQueue(id: Long, up: Boolean) {
        val queue = downloadDao.getQueue()
        val index = queue.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in queue.indices) return
        // Re-insert at the target slot, then re-number every position so the
        // ordering stays stable even when rows shared a queue_order value.
        val reordered = queue.toMutableList()
        val item = reordered.removeAt(index)
        reordered.add(target, item)
        reordered.forEachIndexed { position, row ->
            downloadDao.updateQueueOrder(row.id, position.toLong())
        }
    }

    override suspend fun findAnyByUrl(url: String): Download? {
        val normalized = UrlValidator.normalize(url) ?: return null
        return downloadDao.findAnyByUrl(normalized)?.toDomain(null)
    }

    override suspend fun findActiveByUrl(url: String): Download? {
        val normalized = UrlValidator.normalize(url) ?: return null
        return downloadDao.findActiveByUrl(normalized)?.toDomain(null)
    }

    override suspend fun verifyChecksum(
        id: Long,
        algorithm: String,
        expected: String,
    ): DownloadRepository.ChecksumOutcome? {
        val entity = downloadDao.getById(id) ?: return null
        val uri = entity.finalFileUri ?: return null
        val actual = runCatching {
            context.contentResolver.openInputStream(Uri.parse(uri))?.use { stream ->
                com.vertex.dm.core.storage.FileIntegrityVerifier.digest(algorithm, stream)
            }
        }.getOrNull() ?: return null
        downloadDao.updateActualChecksum(id, actual)
        return DownloadRepository.ChecksumOutcome(
            matches = com.vertex.dm.core.storage.FileIntegrityVerifier.matches(expected, actual),
            actual = actual,
        )
    }

    override suspend fun restoreInterrupted() {
        val interrupted = downloadDao.getRunning()
        interrupted.forEach { entity ->
            downloadDao.updateStatus(entity.id, DownloadStatus.PAUSED.name, null)
        }
        // Waiting downloads also become paused after process death.
        downloadDao.getQueue().forEach { entity ->
            val status = runCatching {
                enumValueOf<DownloadStatus>(entity.status)
            }.getOrNull() ?: return@forEach
            if (status.isWaiting) {
                downloadDao.updateStatus(entity.id, DownloadStatus.PAUSED.name, null)
            }
        }
    }

    override suspend fun clearHistory() {
        historyDao.clear()
        // Soft-delete finished rows so they vanish from every screen; purge
        // then frees the storage for real.
        downloadDao.getCompleted().forEach { downloadDao.markDeleted(it.id) }
        downloadDao.purgeDeleted()
    }

    override suspend fun deleteCompletedFile(id: Long): Boolean {
        val entity = downloadDao.getById(id) ?: return false
        val uri = entity.finalFileUri ?: return false
        return runCatching {
            val parsed = Uri.parse(uri)
            if (parsed.scheme == "file") {
                val path = parsed.path ?: return@runCatching false
                File(path).delete()
            } else {
                context.contentResolver.delete(parsed, null, null) > 0
            }
        }.getOrDefault(false)
    }

    companion object {
        internal fun DownloadEntity.toDomain(live: com.vertex.dm.core.downloader.model.DownloadProgress?): Download =
            Download(
                id = id,
                url = url,
                kind = DownloadKind.fromName(kind),
                fileName = finalFileName,
                displayName = displayName,
                mimeType = mimeType,
                category = DownloadCategory.fromNameOrNull(category),
                status = live?.status ?: runCatching {
                    enumValueOf<DownloadStatus>(status)
                }.getOrDefault(DownloadStatus.QUEUED),
                priority = DownloadPriority.fromNameOrNull(priority),
                queueOrder = queueOrder,
                speedLimitBps = speedLimitBytesPerSec,
                totalBytes = live?.totalBytes ?: totalBytes,
                downloadedBytes = live?.downloadedBytes ?: downloadedBytes,
                speedBps = live?.speedBps ?: 0L,
                createdAt = createdAt,
                startedAt = startedAt,
                completedAt = completedAt,
                lastError = live?.errorMessage ?: lastError,
                errorLog = errorLog,
                retryCount = live?.retryCount ?: retryCount,
                maxRetries = maxRetries,
                connectionCount = connectionCount,
                finalFileUri = finalFileUri,
                saveLocationUri = saveLocationUri,
                checksumAlgorithm = checksumAlgorithm,
                expectedChecksum = expectedChecksum,
                actualChecksum = actualChecksum,
                chunks = live?.chunks ?: emptyList(),
                speedSamples = live?.speedSamples ?: emptyList(),
                requiresCharging = requiresCharging,
                requiresUnmeteredNetwork = requiresUnmeteredNetwork,
                networkPolicy = runCatching {
                    enumValueOf<NetworkPolicy>(networkPolicy)
                }.getOrDefault(NetworkPolicy.ANY),
                supportsResume = supportsResume,
                eTag = eTag,
                userAgent = userAgent,
                referrer = referrer,
            )
    }
}
