package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.storage.model.DownloadTarget
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.NetworkType
import com.vertex.dm.core.common.dispatchers.DispatchersProvider
import com.vertex.dm.core.common.domain.NetworkPolicyEvaluator
import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.common.errors.ErrorMapper
import com.vertex.dm.core.common.util.SecretRedactor
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.TorrentFileDao
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.DownloadHistoryEntity
import com.vertex.dm.core.database.entity.TorrentFileEntity
import com.vertex.dm.core.downloader.model.ChunkProgress
import com.vertex.dm.core.downloader.model.DownloadProgress
import com.vertex.dm.core.downloader.model.EngineConditions
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.NetworkMonitor
import com.vertex.dm.core.network.di.DownloadClient
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.storage.ArchiveExtractor
import com.vertex.dm.core.torrent.engine.TorrentEngine
import com.vertex.dm.core.datastore.CookieStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The heart of the app: a singleton engine owning all in-flight downloads.
 *
 * Design:
 * - Room is the source of truth for durable state; the engine keeps only live
 *   per-chunk progress in memory and flushes it at ~1 Hz and on pause/failure.
 * - [pump] is the queue scheduler: it fills free slots from the DB queue
 *   ordered by priority then queue order.
 * - Downloads blocked by network/battery/storage conditions move to a
 *   WAITING_* status and are re-evaluated whenever conditions change.
 * - Pause aborts OkHttp calls immediately so sockets do not linger.
 * - Elapsed-time measurements use [System.nanoTime] (monotonic) — wall-clock
 *   time is only used for persisted timestamps shown to the user.
 */
@Singleton
class DownloadEngine @Inject constructor(
    private val downloadDao: DownloadDao,
    private val chunkDao: DownloadChunkDao,
    private val historyDao: DownloadHistoryDao,
    private val torrentMetadataDao: com.vertex.dm.core.database.dao.TorrentMetadataDao,
    private val torrentFileDao: TorrentFileDao,
    private val linkProber: LinkProber,
    private val mediaDownloader: com.vertex.dm.core.downloader.media.MediaManifestDownloader,
    private val cookieStore: CookieStore,
    private val archiveExtractor: ArchiveExtractor,
    private val torrentEngine: TorrentEngine,
    networkMonitor: NetworkMonitor,
    private val storageManager: StorageManager,
    private val configSource: EngineConfigSource,
    private val conditionsSource: EngineConditionsSource,
    @DownloadClient private val client: OkHttpClient,
    dispatchers: DispatchersProvider,
) {

    private val ioDispatcher = dispatchers.io
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val pumpMutex = Mutex()
    private val rateLimiterFactory = RateLimiterFactory()
    private val logTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

    /** Per-download live state: cancellation job, live calls, chunk progress. */
    internal class Handle(
        val id: Long,
        val job: Job,
        val calls: ConcurrentHashMap<Int, Call> = ConcurrentHashMap(),
        val chunkProgress: ConcurrentHashMap<Int, Long> = ConcurrentHashMap(),
        val speedTracker: SpeedTracker = SpeedTracker(),
    ) {
        fun abortCalls() {
            calls.values.forEach { runCatching { it.cancel() } }
            calls.clear()
        }
    }

    private val handles = ConcurrentHashMap<Long, Handle>()
    /** Per-host connection gates. Rebuilt when the user changes the limit. */
    private val serverLimiters = ConcurrentHashMap<String, Semaphore>()

    private val progressInternal =
        MutableStateFlow<Map<Long, DownloadProgress>>(emptyMap())

    /** Live snapshots for UI + notifications. */
    val progress: StateFlow<Map<Long, DownloadProgress>> = progressInternal.asStateFlow()

    @Volatile
    private var globalLimiter: RateLimiter = UnlimitedRateLimiter

    init {
        scope.launch {
            configSource.config.collect { config ->
                updateGlobalLimiter(config, conditionsSource.conditions.value)
                serverLimiters.clear()
                pump()
            }
        }
        scope.launch {
            conditionsSource.conditions.collect { conditions ->
                updateGlobalLimiter(configSource.config.value, conditions)
                pump()
            }
        }
        scope.launch {
            networkMonitor.status.collect { pump() }
        }
    }

    private fun effectiveGlobalSpeedLimitBps(config: EngineConfig, conditions: EngineConditions): Long {
        val mobileCap = config.mobileSpeedLimitBps
        val globalCap = config.globalSpeedLimitBps
        return if (conditions.networkMetered && mobileCap > 0L) {
            if (globalCap > 0L) minOf(globalCap, mobileCap) else mobileCap
        } else {
            globalCap
        }
    }

    private fun updateGlobalLimiter(config: EngineConfig, conditions: EngineConditions) {
        globalLimiter = rateLimiterFactory.create(effectiveGlobalSpeedLimitBps(config, conditions))
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    suspend fun enqueue(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        if (parseStatus(entity.status)?.isTerminal == true) return
        downloadDao.updateStatus(id, DownloadStatus.QUEUED.name, null)
        pump()
    }

    suspend fun pause(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        val status = parseStatus(entity.status)
        // Never rewind terminal states (e.g. COMPLETED) or a double pause.
        if (status == null || status.isTerminal || status == DownloadStatus.PAUSED) return
        val handle = handles[id]
        if (DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT) {
            torrentEngine.pause(id)
        }
        downloadDao.updateStatus(id, DownloadStatus.PAUSED.name, null)
        handle?.abortCalls()
        handle?.job?.cancel()
        flushProgress(handle)
        emitSimple(id, DownloadStatus.PAUSED)
        pump()
    }

    suspend fun resume(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        if (parseStatus(entity.status)?.isTerminal == true) return
        downloadDao.updateStatus(id, DownloadStatus.QUEUED.name, null)
        pump()
    }

    suspend fun cancel(id: Long, deleteTempFiles: Boolean = true) {
        val entity = downloadDao.getById(id)
        val status = entity?.status?.let { parseStatus(it) }
        // Terminal states other than CANCELED must never be rewritten.
        if (entity != null && status != null && status.isTerminal &&
            status != DownloadStatus.CANCELED
        ) {
            return
        }
        val handle = handles[id]
        if (entity != null && DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT) {
            torrentEngine.cancel(id, deleteData = deleteTempFiles)
        }
        downloadDao.updateStatus(id, DownloadStatus.CANCELED.name, null)
        handle?.abortCalls()
        handle?.job?.cancel()
        val chunks = chunkDao.getByDownloadId(id)
        chunkDao.deleteForDownload(id)
        if (deleteTempFiles) {
            chunks.forEach { runCatching { File(it.tempFilePath).delete() } }
            runCatching { storageManager.tempDirFor(id).deleteRecursively() }
        }
        progressInternal.update { it - id }
        pump()
    }

    suspend fun restart(id: Long) {
        val entity = downloadDao.getById(id)
        val handle = handles[id]
        if (entity != null && DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT) {
            torrentEngine.cancel(id, deleteData = true)
        }
        handle?.abortCalls()
        handle?.job?.cancel()
        val chunks = chunkDao.getByDownloadId(id)
        chunkDao.deleteForDownload(id)
        chunks.forEach { runCatching { File(it.tempFilePath).delete() } }
        runCatching { storageManager.tempDirFor(id).deleteRecursively() }
        progressInternal.update { it - id }
        downloadDao.restartWith(
            id = id,
            status = DownloadStatus.QUEUED.name,
            startedAt = System.currentTimeMillis(),
        )
        downloadDao.updateDownloadedBytes(id, 0)
        downloadDao.getById(id)?.let { downloadDao.update(it.copy(errorLog = null)) }
        pump()
    }

    suspend fun retry(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        val status = parseStatus(entity.status)
        if (status != DownloadStatus.FAILED &&
            status != DownloadStatus.CANCELED &&
            status != DownloadStatus.EXPIRED
        ) {
            return
        }
        downloadDao.updateStatus(id, DownloadStatus.QUEUED.name, null)
        pump()
    }

    suspend fun pauseAll() {
        downloadDao.getRunning().forEach { pause(it.id) }
        downloadDao.getQueue().forEach { entity ->
            if (parseStatus(entity.status) == DownloadStatus.QUEUED) {
                downloadDao.updateStatus(entity.id, DownloadStatus.PAUSED.name, null)
            }
        }
    }

    suspend fun resumeAll() {
        downloadDao.getQueue().forEach { entity ->
            val status = parseStatus(entity.status) ?: return@forEach
            if (status == DownloadStatus.PAUSED || status.isWaiting) {
                downloadDao.updateStatus(entity.id, DownloadStatus.QUEUED.name, null)
            }
        }
        pump()
    }

    suspend fun retryAllFailed() {
        downloadDao.getFailed().forEach { retry(it.id) }
    }

    fun isActive(id: Long): Boolean = handles.containsKey(id)

    val activeCount: Int get() = handles.size

    /** Starts a download immediately, bypassing the max-concurrent queue slot limit (TOR-15). */
    suspend fun forceStart(id: Long) {
        val entity = downloadDao.getById(id) ?: return
        if (handles.containsKey(id)) return
        downloadDao.updateStatus(id, DownloadStatus.QUEUED.name, null)
        launchDownload(entity)
    }

    suspend fun setTorrentFilePriorities(downloadId: Long, priorities: Map<Int, Int>) {
        priorities.forEach { (fileIndex, prio) ->
            torrentFileDao.updateSelection(downloadId, fileIndex, prio != TorrentFileEntity.PRIORITY_IGNORE, prio)
        }
        torrentEngine.setFilePriorities(downloadId, priorities)
    }

    suspend fun setTorrentSequential(downloadId: Long, enabled: Boolean) {
        torrentMetadataDao.setSequentialDownload(downloadId, enabled)
        torrentEngine.setSequentialDownload(downloadId, enabled)
    }

    fun forceRecheckTorrent(downloadId: Long) = torrentEngine.forceRecheck(downloadId)
    fun forceReannounceTorrent(downloadId: Long) = torrentEngine.forceReannounce(downloadId)
    fun addTorrentTracker(downloadId: Long, trackerUrl: String): Boolean =
        torrentEngine.addTracker(downloadId, trackerUrl)
    fun getTorrentDetails(downloadId: Long): TorrentEngine.DetailsSnapshot? =
        torrentEngine.getDetailsSnapshot(downloadId)

    // ---------------------------------------------------------------------
    // Queue scheduling
    // ---------------------------------------------------------------------

    private suspend fun pump() = pumpMutex.withLock {
        val config = configSource.config.first()
        var free = config.maxConcurrentDownloads - handles.size
        while (free > 0) {
            val next = nextEligible(config) ?: break
            launchDownload(next)
            free--
        }
    }

    private suspend fun nextEligible(config: EngineConfig): DownloadEntity? {
        val queue = downloadDao.getQueue()
        val conditions = conditionsSource.conditions.first()
        return queue.firstOrNull { entity ->
            val status = parseStatus(entity.status) ?: DownloadStatus.QUEUED
            when {
                handles.containsKey(entity.id) -> false
                status == DownloadStatus.QUEUED -> true
                // With auto-resume disabled, parked downloads stay parked until
                // the user explicitly resumes (resume() re-queues them).
                status.isWaiting && config.autoResume ->
                    conditionsNowAllow(entity, config, conditions)
                else -> false
            }
        }
    }

    private fun conditionsNowAllow(
        entity: DownloadEntity,
        config: EngineConfig,
        conditions: EngineConditions,
    ): Boolean {
        val network = conditions.asNetworkStatus()
        val decision = NetworkPolicyEvaluator.evaluate(
            globalPolicy = config.networkPolicy,
            perDownloadRequiresUnmetered = entity.requiresUnmeteredNetwork,
            network = network,
            honorDataSaver = config.honorDataSaver,
        )
        if (decision !is NetworkPolicyEvaluator.Decision.Allowed) return false
        if (DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT &&
            config.torrentRequireVpn &&
            conditions.networkType != NetworkType.VPN
        ) {
            return false
        }

        if ((config.downloadOnlyWhileCharging || entity.requiresCharging) &&
            !conditions.isCharging
        ) {
            return false
        }
        if (config.pauseOnLowBattery &&
            conditions.batteryPercent <= config.lowBatteryThresholdPercent &&
            !conditions.isCharging
        ) {
            return false
        }
        return true
    }

    private fun EngineConditions.asNetworkStatus(): NetworkStatus = NetworkStatus(
        type = networkType,
        isMetered = networkMetered,
        isRoaming = networkRoaming,
        isInternetValidated = networkValidated,
        isDataSaverActive = networkDataSaver,
    )

    private fun launchDownload(entity: DownloadEntity) {
        val handleJob = SupervisorJob(scope.coroutineContext[Job])
        val handle = Handle(entity.id, handleJob)
        handles[entity.id] = handle
        handleJob.invokeOnCompletion { handles.remove(entity.id) }
        scope.launch(handleJob) {
            try {
                runDownload(entity.id, handle)
            } finally {
                // Always complete the handle job so the map entry is freed.
                handleJob.complete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // Download execution
    // ---------------------------------------------------------------------

    /** Thrown internally when a gate (network/battery/storage) parks the download. */
    private class WaitingException(val status: DownloadStatus) : Exception()

    private suspend fun runDownload(id: Long, handle: Handle) {
        var restartAttempts = 0
        try {
            var entity = downloadDao.getById(id) ?: return
            setStatus(id, DownloadStatus.PREPARING)

            if (DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT) {
                gateConditions(entity)
                runTorrentDownload(entity)
                return
            }

            if (entity.url.startsWith("ftp://", ignoreCase = true) ||
                entity.url.startsWith("ftps://", ignoreCase = true)
            ) {
                gateConditions(entity)
                runFtpDownload(handle, entity)
                return
            }

            // --- Probe link metadata on first attempt ------------------------
            if (!entity.serverSupportsRange && entity.totalBytes <= 0 && entity.retryCount == 0) {
                entity = probeAndUpdate(id, entity) ?: return
            }

            // --- Condition gates ---------------------------------------------
            gateConditions(entity)

            if (DownloadKind.fromName(entity.kind) != DownloadKind.DIRECT) {
                runMediaDownload(entity)
                return
            }

            // --- Chunk planning ------------------------------------------------
            var chunks = chunkDao.getByDownloadId(id)
            if (chunks.isEmpty()) {
                chunks = planAndInsertChunks(entity)
            }
            handle.chunkProgress.putAll(chunks.associate { it.chunkIndex to it.downloadedBytes })
            handle.speedTracker.onBytes(handle.chunkProgress.values.sum())

            // --- Run all chunks -------------------------------------------------
            setStatus(id, DownloadStatus.DOWNLOADING)
            while (true) {
                try {
                    runChunks(handle, entity, chunks)
                    break
                } catch (e: VertexError.SourceChanged) {
                    restartAttempts++
                    if (restartAttempts > MAX_SOURCE_RESTARTS) throw e
                    // The server sent the full body (or a misaligned range) —
                    // every part file is stale. Wipe them, re-probe and re-plan.
                    chunks = restartAfterSourceChange(id, handle, entity)
                    entity = downloadDao.getById(id) ?: return
                }
            }

            // --- Assemble & verify ----------------------------------------------
            finishDownload(handle, entity, chunks)
        } catch (w: WaitingException) {
            flushProgress(handle)
            downloadDao.updateStatus(id, w.status.name, null)
            emitSimple(id, w.status)
            progressInternal.update { it - id }
        } catch (ce: CancellationException) {
            // Pause/cancel: caller already updated the DB status.
            flushProgress(handle)
            progressInternal.update { it - id }
        } catch (e: VertexError) {
            when (e) {
                // User-initiated stop: status already persisted by pause()/cancel().
                is VertexError.Canceled, is VertexError.Paused -> {
                    flushProgress(handle)
                    progressInternal.update { it - id }
                }

                is VertexError.NetworkLost -> {
                    flushProgress(handle)
                    downloadDao.updateStatus(id, DownloadStatus.WAITING_FOR_NETWORK.name, e.message)
                    emitSimple(id, DownloadStatus.WAITING_FOR_NETWORK)
                    progressInternal.update { it - id }
                }

                is VertexError.LinkExpired -> {
                    flushProgress(handle)
                    downloadDao.updateStatus(id, DownloadStatus.EXPIRED.name, e.message)
                    emitSimple(id, DownloadStatus.EXPIRED, e.message)
                    progressInternal.update { it - id }
                }

                else -> {
                    flushProgress(handle)
                    failDownload(id, e)
                    progressInternal.update { it - id }
                }
            }
        } catch (t: Throwable) {
            flushProgress(handle)
            failDownload(id, ErrorMapper.fromThrowable(t))
            progressInternal.update { it - id }
        } finally {
            pump()
        }
    }

    /** Probes the URL and persists fresh server metadata; returns the updated row. */
    private suspend fun probeAndUpdate(id: Long, entity: DownloadEntity): DownloadEntity? {
        val config = configSource.config.first()
        val headers = withCookies(entity.url, parseHeaders(entity.headersJson))
        linkProber.probe(entity.url, entity.userAgent, config.connectTimeoutSeconds, headers).fold(
            onSuccess = { info ->
                downloadDao.updateServerInfo(
                    id = id,
                    totalBytes = info.totalBytes,
                    etag = info.eTag,
                    lastModified = info.lastModified,
                    supportsRange = info.supportsRange,
                    mimeType = info.mimeType,
                )
            },
            onFailure = { throw it },
        )
        return downloadDao.getById(id)
    }

    /** Plans chunk rows for [entity] and persists them. */
    private suspend fun planAndInsertChunks(entity: DownloadEntity): List<DownloadChunkEntity> {
        val plan = ChunkPlanner.plan(
            totalBytes = entity.totalBytes,
            supportsRange = entity.serverSupportsRange,
            requestedConnections = entity.connectionCount,
        )
        val tempDir = storageManager.tempDirFor(entity.id)
        val rows = plan.mapIndexed { index, part ->
            DownloadChunkEntity(
                downloadId = entity.id,
                chunkIndex = index,
                startByte = part.startByte,
                endByte = part.endByte,
                downloadedBytes = 0,
                status = "PENDING",
                tempFilePath = File(
                    tempDir,
                    ChunkDownloadTask.fileNameFor(entity.id, index),
                ).absolutePath,
                eTag = entity.eTag,
                lastUpdated = System.currentTimeMillis(),
            )
        }
        chunkDao.insertAll(rows)
        return rows
    }

    /**
     * Recovery after the server reported the source changed (200 to a Range
     * request, misaligned 206 or 416 on resume): wipes stale part data,
     * re-probes metadata and builds a fresh chunk plan.
     */
    private suspend fun restartAfterSourceChange(
        id: Long,
        handle: Handle,
        entity: DownloadEntity,
    ): List<DownloadChunkEntity> {
        runCatching { storageManager.tempDirFor(id).deleteRecursively() }
        chunkDao.deleteForDownload(id)
        handle.chunkProgress.clear()
        handle.speedTracker.reset()

        // Re-probe (size/ETag may have changed); failure falls back to old info.
        val config = configSource.config.first()
        val headers = withCookies(entity.url, parseHeaders(entity.headersJson))
        linkProber.probe(entity.url, entity.userAgent, config.connectTimeoutSeconds, headers).onSuccess { info ->
            downloadDao.updateServerInfo(
                id = id,
                totalBytes = info.totalBytes,
                etag = info.eTag,
                lastModified = info.lastModified,
                supportsRange = info.supportsRange,
                mimeType = info.mimeType,
            )
        }
        val current = downloadDao.getById(id) ?: entity
        val fresh = planAndInsertChunks(current)
        handle.chunkProgress.putAll(fresh.associate { it.chunkIndex to it.downloadedBytes })
        handle.speedTracker.onBytes(0)
        return fresh
    }

    private suspend fun withCookies(url: String, headers: Map<String, String>): Map<String, String> {
        if (headers.keys.any { it.equals("Cookie", true) }) return headers
        val cookie = cookieStore.cookieHeaderFor(url) ?: return headers
        return headers + ("Cookie" to cookie)
    }

    private fun effectiveSpeedLimitBps(globalBps: Long, perDownloadBps: Long): Long = when {
        globalBps > 0L && perDownloadBps > 0L -> minOf(globalBps, perDownloadBps)
        globalBps > 0L -> globalBps
        perDownloadBps > 0L -> perDownloadBps
        else -> 0L
    }

    private suspend fun runFtpDownload(handle: Handle, entity: DownloadEntity) {
        val config = configSource.config.first()
        val perDownload = rateLimiterFactory.create(entity.speedLimitBytesPerSec)
        val limiter = CompositeRateLimiter(listOf({ globalLimiter }, { perDownload }))
        val tempDir = storageManager.tempDirFor(entity.id)
        val partFile = File(tempDir, ChunkDownloadTask.fileNameFor(entity.id, 0))
        val existingBytes = if (partFile.exists()) partFile.length() else 0L
        setStatus(entity.id, DownloadStatus.DOWNLOADING)

        val task = FtpDownloadTask(
            url = entity.url,
            tempFile = partFile,
            alreadyDownloaded = existingBytes,
            rateLimiter = limiter,
            connectTimeoutMs = config.connectTimeoutSeconds * 1_000,
            readTimeoutMs = config.readTimeoutSeconds * 1_000,
            bufferSize = (config.defaultBufferSizeKb * 1024).coerceIn(8 * 1024, 1024 * 1024),
        )
        var lastEmitNanos = 0L
        var currentTotal = entity.totalBytes
        val result = withContext(ioDispatcher) {
            task.execute(
                isCanceled = { !handle.job.isActive },
                onTotalKnown = { total ->
                    currentTotal = total
                    downloadDao.updateTotalBytes(entity.id, total)
                },
                onProgress = { done ->
                    handle.chunkProgress[0] = done
                    handle.speedTracker.onBytes(done)
                    val now = System.nanoTime()
                    if (now - lastEmitNanos >= 500_000_000L) {
                        lastEmitNanos = now
                        val speed = handle.speedTracker.speedBps()
                        handle.speedTracker.pushSparklineSample(speed)
                        progressInternal.update { map ->
                            map + (entity.id to DownloadProgress(
                                downloadId = entity.id,
                                status = DownloadStatus.DOWNLOADING,
                                downloadedBytes = done,
                                totalBytes = currentTotal,
                                speedBps = speed,
                                activeConnections = 1,
                                retryCount = entity.retryCount,
                                speedSamples = handle.speedTracker.sparklineSamples(),
                            ))
                        }
                    }
                },
            )
        }
        val syntheticChunk = DownloadChunkEntity(
            downloadId = entity.id,
            chunkIndex = 0,
            startByte = 0,
            endByte = (result.totalBytes - 1).coerceAtLeast(0L),
            downloadedBytes = result.downloadedBytes,
            status = "DONE",
            tempFilePath = partFile.absolutePath,
            eTag = null,
            lastUpdated = System.currentTimeMillis(),
        )
        downloadDao.updateTotalBytes(entity.id, result.totalBytes)
        val refreshed = downloadDao.getById(entity.id) ?: entity.copy(totalBytes = result.totalBytes)
        finishDownload(handle, refreshed, listOf(syntheticChunk))
    }

    private suspend fun runTorrentDownload(entity: DownloadEntity) {
        val config = configSource.config.first()
        val conditions = conditionsSource.conditions.first()
        var appliedLimitBps = effectiveSpeedLimitBps(
            effectiveGlobalSpeedLimitBps(config, conditions),
            entity.speedLimitBytesPerSec,
        )
        var lastGateCheckNanos = System.nanoTime()
        setStatus(entity.id, DownloadStatus.DOWNLOADING)
        val source = if (entity.url.startsWith("magnet:", ignoreCase = true)) {
            TorrentEngine.Source.Magnet(entity.url)
        } else {
            val sourceUri = torrentSourceUri(entity)
                ?: throw VertexError.InvalidUrl(entity.url)
            TorrentEngine.Source.LocalTorrent(sourceUri)
        }

        val savedMeta = torrentMetadataDao.getByDownloadId(entity.id)
        val savedFiles = torrentFileDao.getForDownload(entity.id)
        val filePriorities = savedFiles.associate { row ->
            row.fileIndex to if (row.selected) row.priority else TorrentFileEntity.PRIORITY_IGNORE
        }
        // Battery-aware connection throttling when battery is near low threshold (TOR-23).
        val effectiveMaxConns = if (!conditions.isCharging &&
            conditions.batteryPercent <= config.lowBatteryThresholdPercent + 10
        ) {
            (config.torrentConfig.maxConnections / 2).coerceAtLeast(20)
        } else {
            config.torrentConfig.maxConnections
        }
        val effectiveTorrentConfig = config.torrentConfig.copy(
            maxConnections = effectiveMaxConns,
            sequentialDownload = savedMeta?.sequentialDownload ?: false,
            filePriorities = filePriorities,
            maxSeedRatio = savedMeta?.seedRatioLimit?.takeIf { it > 0f } ?: config.torrentConfig.maxSeedRatio,
        )

        val result = torrentEngine.run(
            downloadId = entity.id,
            source = source,
            requestedSpeedLimitBps = appliedLimitBps,
            config = effectiveTorrentConfig,
            onMetadataResolved = { name, totalBytes, pieceLength, pieceCount, isPrivate, files ->
                torrentMetadataDao.updateResolvedMetadata(
                    downloadId = entity.id,
                    state = "READY",
                    name = name,
                    totalSize = totalBytes,
                    fileCount = files.size,
                    pieceLength = pieceLength,
                    pieceCount = pieceCount,
                    isPrivate = isPrivate,
                )
                if (torrentFileDao.getForDownload(entity.id).isEmpty() && files.isNotEmpty()) {
                    torrentFileDao.insertAll(
                        files.map { f ->
                            TorrentFileEntity(
                                downloadId = entity.id,
                                fileIndex = f.index,
                                path = f.path,
                                sizeBytes = f.sizeBytes,
                                priority = TorrentFileEntity.PRIORITY_NORMAL,
                                selected = true,
                            )
                        },
                    )
                }
            },
        ) { snapshot ->
            val currentConfig = configSource.config.first()
            val currentConditions = conditionsSource.conditions.first()
            val effectiveLimit = effectiveSpeedLimitBps(
                effectiveGlobalSpeedLimitBps(currentConfig, currentConditions),
                entity.speedLimitBytesPerSec,
            )
            if (effectiveLimit != appliedLimitBps) {
                appliedLimitBps = effectiveLimit
                torrentEngine.setDownloadLimit(entity.id, effectiveLimit)
            }
            val nowNanos = System.nanoTime()
            if (nowNanos - lastGateCheckNanos >= 5_000_000_000L) {
                lastGateCheckNanos = nowNanos
                gateRuntimeConditions(entity)
                checkFreeSpace(entity.copy(totalBytes = snapshot.totalBytes, downloadedBytes = snapshot.downloadedBytes), currentConfig)
            }
            downloadDao.updateTotalBytes(entity.id, snapshot.totalBytes)
            downloadDao.updateDownloadedBytes(entity.id, snapshot.downloadedBytes)
            progressInternal.update { map ->
                map + (entity.id to DownloadProgress(
                    downloadId = entity.id,
                    status = if (snapshot.paused) DownloadStatus.PAUSED else DownloadStatus.DOWNLOADING,
                    downloadedBytes = snapshot.downloadedBytes,
                    totalBytes = snapshot.totalBytes,
                    speedBps = snapshot.downloadRateBps,
                    activeConnections = snapshot.peers,
                    retryCount = entity.retryCount,
                    errorMessage = null,
                    uploadSpeedBps = snapshot.uploadRateBps,
                    seeds = snapshot.seeds,
                    shareRatio = snapshot.shareRatio,
                    isSeeding = snapshot.seeding,
                ))
            }
        }

        val current = downloadDao.getById(entity.id) ?: return
        val category = DownloadCategory.fromNameOrNull(current.category) ?: DownloadCategory.OTHER
        val rootName = current.finalFileName.ifBlank { "torrent-${entity.id}" }
        val preparedDirectoryUri = storageManager.exportDirectory(
            sourceDirectory = result.directory,
            treeUri = current.saveLocationUri,
            rootName = rootName,
            policy = parseConflictPolicy(current.conflictPolicy) ?: config.conflictPolicy,
        )
        val now = System.currentTimeMillis()
        downloadDao.updateTotalBytes(entity.id, result.totalBytes)
        downloadDao.updateDownloadedBytes(entity.id, result.downloadedBytes)
        downloadDao.completeDownload(entity.id, preparedDirectoryUri, now)
        historyDao.insert(
            DownloadHistoryEntity(
                downloadId = entity.id,
                filePath = preparedDirectoryUri,
                fileName = rootName,
                fileSize = result.totalBytes,
                category = category.name,
                mimeType = "application/x-bittorrent",
                completedAt = now,
                openedAt = null,
                favorite = false,
                sourceUrl = entity.url,
            ),
        )
        downloadDao.updateStatus(entity.id, DownloadStatus.COMPLETED.name, null)
        result.directory.deleteRecursively()
        progressInternal.update { it - entity.id }
    }

    private suspend fun torrentSourceUri(entity: DownloadEntity): String? =
        torrentMetadataDao.getByDownloadId(entity.id)?.sourceUri

    private suspend fun runMediaDownload(entity: DownloadEntity) {
        val kind = DownloadKind.fromName(entity.kind)
        val config = configSource.config.first()
        val headers = withCookies(entity.url, parseHeaders(entity.headersJson))
        val defaultName = if (kind == DownloadKind.HLS) "video.ts" else "video.mp4"
        val rawName = entity.finalFileName.ifBlank { defaultName }
        val baseName = if (rawName.substringAfterLast('.', "") == rawName) rawName + if (kind == DownloadKind.HLS) ".ts" else ".mp4" else rawName
        val tempRoot = storageManager.tempDirFor(entity.id).apply { mkdirs() }
        setStatus(entity.id, DownloadStatus.DOWNLOADING)
        val perDownload = rateLimiterFactory.create(entity.speedLimitBytesPerSec)
        val mediaLimiter = CompositeRateLimiter(listOf({ globalLimiter }, { perDownload }))
        val mediaSpeed = SpeedTracker()
        val result = mediaDownloader.download(
            client = client.newBuilder()
                .connectTimeout(config.connectTimeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(config.readTimeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
                .build(),
            manifestUrl = entity.url,
            outputDir = tempRoot,
            baseName = baseName,
            kind = if (kind == DownloadKind.HLS) com.vertex.dm.core.downloader.media.MediaManifestDownloader.Kind.HLS else com.vertex.dm.core.downloader.media.MediaManifestDownloader.Kind.DASH,
            headers = headers,
            maxConcurrency = entity.connectionCount,
            rateLimiter = mediaLimiter,
        ) { done, total ->
            mediaSpeed.onBytes(done)
            val speed = mediaSpeed.speedBps()
            mediaSpeed.pushSparklineSample(speed)
            progressInternal.update { map ->
                map + (entity.id to DownloadProgress(
                    downloadId = entity.id,
                    status = DownloadStatus.DOWNLOADING,
                    downloadedBytes = done,
                    totalBytes = total,
                    speedBps = speed,
                    activeConnections = entity.connectionCount.coerceIn(1, 16),
                    retryCount = entity.retryCount,
                    speedSamples = mediaSpeed.sparklineSamples(),
                    errorMessage = null,
                ))
            }
        }
        downloadDao.updateTotalBytes(entity.id, result.totalBytes)
        val current = downloadDao.getById(entity.id) ?: return
        val target = storageManager.resolveTarget(current.finalFileName.ifBlank { baseName }, current.mimeType, DownloadCategory.fromNameOrNull(current.category), current.saveLocationUri)
        val prepared = storageManager.prepareTarget(target, parseConflictPolicy(current.conflictPolicy) ?: config.conflictPolicy)
        withContext(ioDispatcher) {
            result.file.inputStream().use { input -> storageManager.openOutput(prepared).use { output -> input.copyTo(output, 256 * 1024) } }
        }
        val now = System.currentTimeMillis()
        downloadDao.updateDownloadedBytes(entity.id, result.totalBytes)
        downloadDao.completeDownload(entity.id, prepared.uri, now)
        historyDao.insert(
            DownloadHistoryEntity(
                downloadId = entity.id,
                filePath = prepared.uri,
                fileName = prepared.displayName,
                fileSize = result.totalBytes,
                category = entity.category,
                mimeType = entity.mimeType,
                completedAt = now,
                openedAt = null,
                favorite = false,
                sourceUrl = entity.url,
            ),
        )
        var extractionError: String? = null
        if (!entity.archiveExtracted && config.autoExtractArchives &&
            DownloadCategory.fromNameOrNull(entity.category) == DownloadCategory.ARCHIVE &&
            entity.finalFileName.lowercase(Locale.US).endsWith(".zip")
        ) {
            try {
                archiveExtractor.extractZip(prepared.uri, entity.saveLocationUri, entity.finalFileName)
                downloadDao.markArchiveExtracted(entity.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                // The download itself remains COMPLETED; extraction is an auxiliary operation.
                extractionError = "Archive extraction failed: ${error.message}"
            }
        }
        if (config.autoRemoveCompletedDownloads) downloadDao.markDeleted(entity.id)
        downloadDao.updateStatus(entity.id, DownloadStatus.COMPLETED.name, extractionError)
        result.file.delete()
        tempRoot.deleteRecursively()
        progressInternal.update { it - entity.id }
    }

    private fun scheduleAllowsNow(config: EngineConfig, conditions: EngineConditions): Boolean {
        if (config.scheduleDaysMask == 0) return true
        if (config.scheduleWifiOnly && conditions.networkType != NetworkType.WIFI) return false
        return DownloadScheduleEvaluator.allowsNow(
            daysMask = config.scheduleDaysMask,
            startMinutes = config.scheduleStartMinutes,
            endMinutes = config.scheduleEndMinutes,
            now = java.time.ZonedDateTime.now(),
        )
    }

    private suspend fun gateRuntimeConditions(entity: DownloadEntity): EngineConfig {
        val config = configSource.config.first()
        val conditions = conditionsSource.conditions.first()

        when (
            val decision = NetworkPolicyEvaluator.evaluate(
                globalPolicy = config.networkPolicy,
                perDownloadRequiresUnmetered = entity.requiresUnmeteredNetwork,
                network = conditions.asNetworkStatus(),
                honorDataSaver = config.honorDataSaver,
            )
        ) {
            is NetworkPolicyEvaluator.Decision.Blocked ->
                throw WaitingException(decision.waitingStatus)

            NetworkPolicyEvaluator.Decision.Allowed -> Unit
        }

        // Torrent VPN kill-switch: never transfer BitTorrent traffic when VPN drops (TOR-17).
        if (DownloadKind.fromName(entity.kind) == DownloadKind.TORRENT &&
            config.torrentRequireVpn &&
            conditions.networkType != NetworkType.VPN
        ) {
            throw WaitingException(DownloadStatus.WAITING_FOR_NETWORK)
        }

        if ((config.downloadOnlyWhileCharging || entity.requiresCharging) &&
            !conditions.isCharging
        ) {
            throw WaitingException(DownloadStatus.WAITING_FOR_BATTERY)
        }
        if (config.pauseOnLowBattery &&
            conditions.batteryPercent <= config.lowBatteryThresholdPercent &&
            !conditions.isCharging
        ) {
            throw WaitingException(DownloadStatus.WAITING_FOR_BATTERY)
        }

        if (config.scheduleDaysMask != 0 && !scheduleAllowsNow(config, conditions)) {
            throw WaitingException(DownloadStatus.WAITING_FOR_SCHEDULE)
        }
        return config
    }

    private suspend fun gateConditions(entity: DownloadEntity) {
        val config = gateRuntimeConditions(entity)
        checkFreeSpace(entity, config)
    }

    private fun checkFreeSpace(entity: DownloadEntity, config: EngineConfig) {
        val remaining =
            if (entity.totalBytes > 0) (entity.totalBytes - entity.downloadedBytes).coerceAtLeast(0L) else 0L
        val required = remaining + config.minFreeStorageBytes
        if (required > 0L) {
            val available = storageManager.freeBytesAtTree(entity.saveLocationUri)
            if (available in 1 until required) {
                throw WaitingException(DownloadStatus.WAITING_FOR_STORAGE)
            }
        }
    }

    private suspend fun runChunks(
        handle: Handle,
        entity: DownloadEntity,
        chunks: List<DownloadChunkEntity>,
    ) {
        val config = configSource.config.first()
        val perDownload = rateLimiterFactory.create(entity.speedLimitBytesPerSec)
        val limiter = CompositeRateLimiter(listOf({ globalLimiter }, { perDownload }))
        val headers = withCookies(entity.url, parseHeaders(entity.headersJson))
        val bufferSize = (config.defaultBufferSizeKb * 1024).coerceIn(8 * 1024, 1024 * 1024)
        // "Automatically retry failed downloads": when off, every chunk gets a
        // single attempt; when on, the per-download maxRetries applies.
        val retryPolicy = RetryPolicy(
            maxRetries = if (config.autoRetry) entity.maxRetries else 0,
        )
        // Timeout settings derive a per-download client; newBuilder() shares
        // the connection pool and dispatcher, so this stays cheap.
        val taskClient = client.newBuilder()
            .connectTimeout(config.connectTimeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSeconds.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            .build()

        kotlinx.coroutines.coroutineScope {
            // Adaptive concurrency gate reduces active workers on 429/503 throttling (CORE-04).
            val adaptiveSemaphore = Semaphore(chunks.size.coerceAtLeast(1))
            val ticker = launch {
                var lastFlushNanos = 0L
                var lastConditionCheckNanos = System.nanoTime()
                while (isActive) {
                    delay(500)
                    val nowNanos = System.nanoTime()
                    if (nowNanos - lastConditionCheckNanos >= 5_000_000_000L) {
                        lastConditionCheckNanos = nowNanos
                        val currentConfig = gateRuntimeConditions(entity)
                        val doneNow = handle.chunkProgress.values.sum()
                        checkFreeSpace(entity.copy(downloadedBytes = doneNow), currentConfig)
                    }
                    val total = handle.chunkProgress.values.sum()
                    handle.speedTracker.onBytes(total)
                    val speed = handle.speedTracker.speedBps()
                    handle.speedTracker.pushSparklineSample(speed)
                    emitLive(handle, entity, chunks, DownloadStatus.DOWNLOADING, speed)
                    val now = System.nanoTime()
                    if (now - lastFlushNanos >= 1_000_000_000L) {
                        lastFlushNanos = now
                        flushProgress(handle)
                    }
                }
            }
            try {
                chunks.map { chunk ->
                    launch {
                        adaptiveSemaphore.acquire()
                        try {
                            runChunkWithRetry(
                                handle, entity, chunk, limiter, taskClient,
                                headers, bufferSize, retryPolicy, config.doNotDownloadWebPages,
                            )
                        } finally {
                            adaptiveSemaphore.release()
                        }
                    }
                }.forEach { it.join() }
            } finally {
                ticker.cancel()
            }
        }
    }

    private suspend fun runChunkWithRetry(
        handle: Handle,
        entity: DownloadEntity,
        chunk: DownloadChunkEntity,
        limiter: RateLimiter,
        taskClient: OkHttpClient,
        headers: Map<String, String>,
        bufferSize: Int,
        retryPolicy: RetryPolicy,
        blockUnexpectedHtml: Boolean,
    ) {
        var attempts = 0
        val expectsHtml = entity.finalFileName.endsWith(".html", ignoreCase = true) ||
            entity.finalFileName.endsWith(".htm", ignoreCase = true)
        while (true) {
            val current = handle.chunkProgress[chunk.chunkIndex] ?: chunk.downloadedBytes
            val task = ChunkDownloadTask(
                client = taskClient,
                url = entity.url,
                userAgent = entity.userAgent,
                referrer = entity.referrer,
                extraHeaders = headers,
                chunkIndex = chunk.chunkIndex,
                startByte = chunk.startByte,
                endByte = chunk.endByte,
                alreadyDownloaded = current,
                tempFile = File(chunk.tempFilePath),
                etag = chunk.eTag ?: entity.eTag,
                rateLimiter = limiter,
                bufferSize = bufferSize,
                callRegistry = handle.calls,
                lastModified = entity.lastModified,
                allowHtml = !blockUnexpectedHtml || expectsHtml,
            )
            try {
                val config = configSource.config.first()
                val outcome = withServerConnectionLimit(entity.url, config.maxConnectionsPerServer) {
                    task.execute(
                        isCanceled = { !handle.job.isActive },
                        onProgress = { cumulative ->
                            handle.chunkProgress[chunk.chunkIndex] = cumulative
                        },
                    )
                }
                when (outcome) {
                    is ChunkDownloadTask.Outcome.Completed -> {
                        handle.chunkProgress[chunk.chunkIndex] = outcome.totalBytes
                        return
                    }
                    ChunkDownloadTask.Outcome.RestartFromZero ->
                        throw VertexError.SourceChanged()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: VertexError.SourceChanged) {
                // Whole-download restart — never retried per chunk.
                throw e
            } catch (e: VertexError.Canceled) {
                // User action, not a failure.
                throw e
            } catch (e: VertexError) {
                if (!retryPolicy.shouldRetry(attempts, e)) throw e
                val backoffMs = retryPolicy.delayForNextAttempt(attempts)
                val waitMs = if (e is VertexError.ServerError && e.retryAfterMs != null) {
                    maxOf(backoffMs, e.retryAfterMs!!)
                } else {
                    backoffMs
                }
                attempts++
                downloadDao.incrementRetry(entity.id, SecretRedactor.redactText(e.message.orEmpty()))
                delay(waitMs)
            } catch (t: Throwable) {
                val e = ErrorMapper.fromThrowable(t)
                if (!retryPolicy.shouldRetry(attempts, e)) throw e
                val waitMs = retryPolicy.delayForNextAttempt(attempts)
                attempts++
                downloadDao.incrementRetry(entity.id, SecretRedactor.redactText(e.message.orEmpty()))
                delay(waitMs)
            }
        }
    }

    private suspend fun <T> withServerConnectionLimit(
        url: String,
        maxConnections: Int,
        block: suspend () -> T,
    ): T {
        if (maxConnections <= 0) return block()
        val host = runCatching {
            val u = java.net.URI(url)
            val scheme = u.scheme?.lowercase()
            val effectivePort = if (u.port > 0) u.port else if (scheme == "https") 443 else 80
            "${u.host?.lowercase() ?: ""}:$effectivePort"
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: return block()
        val limit = maxConnections.coerceIn(1, 64)
        val semaphore = serverLimiters.computeIfAbsent(host) { Semaphore(limit) }
        semaphore.acquire()
        return try {
            block()
        } finally {
            semaphore.release()
        }
    }

    private suspend fun finishDownload(
        handle: Handle,
        entity: DownloadEntity,
        chunks: List<DownloadChunkEntity>,
    ) {
        setStatus(entity.id, DownloadStatus.PREPARING) // assembling phase
        val config = configSource.config.first()
        // Per-download override wins over the global file-exists policy.
        val conflictPolicy = parseConflictPolicy(entity.conflictPolicy)
            ?: config.conflictPolicy
        // Persist the final per-chunk byte counts first — assembly must read
        // authoritative values, never the stale in-memory snapshot.
        flushProgress(handle)
        val finalChunks = chunkDao.getByDownloadId(entity.id).ifEmpty { chunks }
        val category = DownloadCategory.fromNameOrNull(entity.category)
        val target = storageManager.resolveTarget(
            fileName = entity.finalFileName,
            mimeType = entity.mimeType,
            category = category,
            saveLocationTreeUri = entity.saveLocationUri,
            sourceUrl = entity.url,
            folderTemplate = config.folderTemplate,
        )
        val assembler = FileAssembler(storageManager)
        val result = withContext(ioDispatcher) {
            assembler.assemble(
                target = target,
                chunks = finalChunks,
                expectedTotalBytes = entity.totalBytes,
                checksumAlgorithm = entity.checksumAlgorithm,
                expectedChecksum = entity.expectedChecksum,
                conflictPolicy = conflictPolicy,
            )
        }
        val now = System.currentTimeMillis()
        downloadDao.updateDownloadedBytes(entity.id, result.totalBytes)
        result.actualChecksum?.let { downloadDao.updateActualChecksum(entity.id, it) }
        if (config.useServerTimeForFileCreation) {
            storageManager.applyServerLastModified(result.prepared, entity.lastModified)
        }
        downloadDao.completeDownload(entity.id, result.prepared.uri, now)
        var extractionError: String? = null
        if (!entity.archiveExtracted && config.autoExtractArchives &&
            (category == DownloadCategory.ARCHIVE || entity.finalFileName.lowercase(Locale.US).endsWith(".zip")) &&
            entity.finalFileName.lowercase(Locale.US).endsWith(".zip")
        ) {
            try {
                archiveExtractor.extractZip(result.prepared.uri, entity.saveLocationUri, result.prepared.displayName)
                downloadDao.markArchiveExtracted(entity.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                extractionError = SecretRedactor.redactText("Archive extraction failed: ${error.message}")
            }
        }
        if (config.autoRemoveCompletedDownloads) {
            // Keep the completed file and history; only hide it from the active
            // download list, matching the reference manager behavior.
            downloadDao.markDeleted(entity.id)
        }
        downloadDao.updateStatus(entity.id, DownloadStatus.COMPLETED.name, extractionError)
        historyDao.insert(
            DownloadHistoryEntity(
                downloadId = entity.id,
                filePath = result.prepared.uri,
                fileName = result.prepared.displayName,
                fileSize = result.totalBytes,
                category = entity.category,
                mimeType = entity.mimeType,
                completedAt = now,
                openedAt = null,
                favorite = false,
                sourceUrl = entity.url,
            ),
        )
        chunkDao.deleteForDownload(entity.id)
        withContext(ioDispatcher) { assembler.cleanupChunks(finalChunks) }
        progressInternal.update { it - entity.id }
    }

    private suspend fun failDownload(id: Long, error: VertexError) {
        val entity = downloadDao.getById(id)
        val safeMessage = SecretRedactor.redactText(error.message.orEmpty())
        val log = buildString {
            append(entity?.errorLog.orEmpty())
            if (isNotEmpty()) append('\n')
            append('[')
            append(LocalDateTime.now().format(logTimeFormatter))
            append("] ")
            append(safeMessage)
        }.takeLast(2_000)
        downloadDao.updateStatus(id, DownloadStatus.FAILED.name, safeMessage)
        downloadDao.getById(id)?.let { downloadDao.update(it.copy(errorLog = log)) }
    }

    private suspend fun setStatus(id: Long, status: DownloadStatus, error: String? = null) {
        downloadDao.updateStatus(id, status.name, error)
        emitSimple(id, status, error)
    }

    // ---------------------------------------------------------------------
    // Progress plumbing
    // ---------------------------------------------------------------------

    /** Emits a snapshot using live handle data (during active downloading). */
    private fun emitLive(
        handle: Handle,
        entity: DownloadEntity,
        chunks: List<DownloadChunkEntity>,
        status: DownloadStatus,
        speed: Long,
    ) {
        val downloaded = handle.chunkProgress.values.sum()
        val chunkProgress = chunks.map { row ->
            ChunkProgress(
                chunkIndex = row.chunkIndex,
                startByte = row.startByte,
                endByte = row.endByte,
                downloadedBytes = handle.chunkProgress[row.chunkIndex] ?: row.downloadedBytes,
            )
        }.sortedBy { it.chunkIndex }
        progressInternal.update { map ->
            map + (entity.id to DownloadProgress(
                downloadId = entity.id,
                status = status,
                downloadedBytes = downloaded,
                totalBytes = entity.totalBytes,
                speedBps = speed,
                activeConnections = handle.calls.size,
                retryCount = entity.retryCount,
                chunks = chunkProgress,
                speedSamples = handle.speedTracker.sparklineSamples(),
                errorMessage = entity.lastError,
            ))
        }
    }

    /** Emits a lightweight snapshot without live chunk data (state transitions). */
    private suspend fun emitSimple(id: Long, status: DownloadStatus, error: String? = null) {
        val entity = downloadDao.getById(id) ?: return
        val handle = handles[id]
        val downloaded = handle?.chunkProgress?.values?.sum() ?: entity.downloadedBytes
        progressInternal.update { map ->
            if (status.isTerminal && !map.containsKey(id)) {
                map
            } else {
                map + (id to DownloadProgress(
                    downloadId = id,
                    status = status,
                    downloadedBytes = downloaded,
                    totalBytes = entity.totalBytes,
                    speedBps = 0L,
                    activeConnections = 0,
                    retryCount = entity.retryCount,
                    chunks = emptyList(),
                    speedSamples = handle?.speedTracker?.sparklineSamples() ?: emptyList(),
                    errorMessage = error ?: entity.lastError,
                ))
            }
        }
    }

    private suspend fun flushProgress(handle: Handle?) {
        if (handle == null) return
        runCatching {
            val total = handle.chunkProgress.values.sum()
            downloadDao.updateDownloadedBytes(handle.id, total)
            val chunks = chunkDao.getByDownloadId(handle.id)
            chunkDao.updateAll(
                chunks.map {
                    it.copy(
                        downloadedBytes = handle.chunkProgress[it.chunkIndex]
                            ?: it.downloadedBytes,
                        lastUpdated = System.currentTimeMillis(),
                    )
                },
            )
        }
    }

    private fun parseHeaders(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            JSONObject(json).let { obj ->
                obj.keys().asSequence().associateWith { key -> obj.optString(key) }
            }
        }.getOrDefault(emptyMap())
    }

    private fun parseStatus(value: String): DownloadStatus? =
        runCatching { enumValueOf<DownloadStatus>(value) }.getOrNull()

    private fun parseConflictPolicy(value: String?): ConflictPolicy? =
        value?.let { runCatching { enumValueOf<ConflictPolicy>(it) }.getOrNull() }

    private companion object {
        /** Extra full restarts allowed after VertexError.SourceChanged. */
        const val MAX_SOURCE_RESTARTS = 2
    }
}
