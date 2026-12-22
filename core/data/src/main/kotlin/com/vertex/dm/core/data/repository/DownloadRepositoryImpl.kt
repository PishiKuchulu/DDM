package com.vertex.dm.core.data.repository

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadPriority
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.core.storage.FileNameParser
import com.vertex.dm.core.torrent.engine.TorrentEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: VertexDatabase,
    private val downloadDao: DownloadDao,
    private val historyDao: DownloadHistoryDao,
    private val engine: DownloadEngine,
    private val serviceController: DownloadServiceController,
    private val settingsRepository: SettingsRepository,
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

        val headersJson = request.headers.takeIf { it.isNotEmpty() }
            ?.let { JSONObject(it as Map<*, *>).toString() }

        // Defensive sanitization: even callers that bypass AddDownloadUseCase
        // (bulk import, browser interception) must never persist hostile names.
        val safeName = FileNameParser.sanitize(
            request.fileName ?: UrlValidator.lastPathSegment(url) ?: "download",
        )

        val prefs = settingsRepository.current()
        val now = System.currentTimeMillis()
        val entity = buildEntity(request, url, headersJson, safeName, now, prefs.defaultMaxRetries)
        val id = downloadDao.insert(entity)
        if (request.autoStart) {
            serviceController.ensureServiceRunning()
            engine.enqueue(id)
        }
        return id
    }

    override suspend fun addBulk(requests: List<AddDownloadRequest>): List<Long> {
        if (requests.isEmpty()) return emptyList()
        val prefs = settingsRepository.current()
        val baseTime = System.currentTimeMillis()
        val entities = requests.mapIndexedNotNull { idx, request ->
            val url = UrlValidator.normalize(request.url) ?: return@mapIndexedNotNull null
            val headersJson = request.headers.takeIf { it.isNotEmpty() }
                ?.let { JSONObject(it as Map<*, *>).toString() }
            val safeName = FileNameParser.sanitize(
                request.fileName ?: UrlValidator.lastPathSegment(url) ?: "download",
            )
            buildEntity(request, url, headersJson, safeName, baseTime + idx, prefs.defaultMaxRetries)
        }
        if (entities.isEmpty()) return emptyList()
        val ids = database.withTransaction { downloadDao.insertAll(entities) }
        if (requests.any { it.autoStart }) {
            serviceController.ensureServiceRunning()
            ids.firstOrNull()?.let { engine.enqueue(it) }
        }
        return ids
    }

    private fun buildEntity(
        request: AddDownloadRequest,
        url: String,
        headersJson: String?,
        safeName: String,
        now: Long,
        defaultMaxRetries: Int,
    ) = DownloadEntity(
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
        maxRetries = defaultMaxRetries.coerceIn(0, 20),
        connectionCount = request.connections.coerceIn(1, 32),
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
        queueId = request.queueId,
    )

    override suspend fun pause(id: Long) {
        engine.pause(id)
    }

    override suspend fun resume(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        val status = runCatching { enumValueOf<DownloadStatus>(entity.status) }.getOrNull()
        if (status?.isTerminal == true) return
        serviceController.ensureServiceRunning()
        engine.resume(id)
    }

    override suspend fun forceStart(id: Long) {
        serviceController.ensureServiceRunning()
        engine.forceStart(id)
    }

    override suspend fun updateUrl(id: Long, newUrl: String) {
        val normalized = UrlValidator.normalize(newUrl)
            ?: throw com.vertex.dm.core.common.errors.VertexError.InvalidUrl(newUrl)
        downloadDao.updateUrl(id, normalized)
    }

    override suspend fun updateSpeedLimit(id: Long, limitBps: Long) {
        downloadDao.updateSpeedLimit(id, limitBps.coerceAtLeast(0L))
    }

    override suspend fun updateSaveLocation(id: Long, treeUri: String?) {
        downloadDao.updateSaveLocation(id, treeUri)
    }

    override suspend fun setTorrentFilePriorities(downloadId: Long, priorities: Map<Int, Int>) =
        engine.setTorrentFilePriorities(downloadId, priorities)

    override suspend fun setTorrentSequential(downloadId: Long, enabled: Boolean) =
        engine.setTorrentSequential(downloadId, enabled)

    override fun forceRecheckTorrent(downloadId: Long) = engine.forceRecheckTorrent(downloadId)
    override fun forceReannounceTorrent(downloadId: Long) = engine.forceReannounceTorrent(downloadId)
    override fun addTorrentTracker(downloadId: Long, trackerUrl: String): Boolean =
        engine.addTorrentTracker(downloadId, trackerUrl)
    override fun getTorrentDetails(downloadId: Long): TorrentEngine.DetailsSnapshot? =
        engine.getTorrentDetails(downloadId)

    override suspend fun cancel(id: Long) {
        engine.cancel(id)
    }

    override suspend fun restart(id: Long) {
        serviceController.ensureServiceRunning()
        engine.restart(id)
    }

    override suspend fun retry(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        val status = runCatching { enumValueOf<DownloadStatus>(entity.status) }.getOrNull()
        if (status != DownloadStatus.FAILED &&
            status != DownloadStatus.CANCELED &&
            status != DownloadStatus.EXPIRED
        ) {
            return
        }
        serviceController.ensureServiceRunning()
        engine.retry(id)
    }

    override suspend fun pauseAll() {
        engine.pauseAll()
    }

    override suspend fun resumeAll() {
        val hasResumable = downloadDao.getQueue().any { entity ->
            val status = runCatching { enumValueOf<DownloadStatus>(entity.status) }.getOrNull()
            status == DownloadStatus.PAUSED || status?.isWaiting == true
        }
        if (hasResumable) {
            serviceController.ensureServiceRunning()
        }
        engine.resumeAll()
    }

    override suspend fun retryAllFailed() {
        if (downloadDao.getFailed().isNotEmpty()) {
            serviceController.ensureServiceRunning()
        }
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

    override suspend fun moveInQueue(id: Long, up: Boolean) {
        val queue = downloadDao.getQueue()
        val index = queue.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in queue.indices) return
        val targetRow = queue[target]
        // Re-insert at the target slot, aligning priority when crossing a
        // priority band so `ORDER BY priority DESC, queue_order ASC` honors
        // the user's requested visual position.
        val reordered = queue.toMutableList()
        val item = reordered.removeAt(index)
        val updatedItem = if (item.priority != targetRow.priority) {
            downloadDao.updatePriority(item.id, targetRow.priority)
            item.copy(priority = targetRow.priority)
        } else {
            item
        }
        reordered.add(target, updatedItem)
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
                File(parsed.path!!).delete()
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
                headersJson = headersJson,
                speedLimitBps = speedLimitBytesPerSec,
                queueId = queueId,
                activeConnections = live?.activeConnections ?: 0,
                uploadSpeedBps = live?.uploadSpeedBps ?: 0L,
                seeds = live?.seeds ?: 0,
                shareRatio = live?.shareRatio ?: 0f,
                isSeeding = live?.isSeeding ?: false,
            )
    }
}
