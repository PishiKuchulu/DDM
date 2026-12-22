package com.vertex.dm.core.torrent.engine

import android.content.Context
import android.net.Uri
import com.frostwire.jlibtorrent.AnnounceEntry
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.TorrentFlags
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.swig.torrent_flags_t
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.TorrentConfig
import com.vertex.dm.core.torrent.model.TorrentFileDescriptor
import com.vertex.dm.core.torrent.validation.TorrentValidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Singleton

/**
 * Swappable BitTorrent execution boundary (TOR-01).
 *
 * No native jlibtorrent objects escape this interface — Vertex owns lifecycle,
 * persistence, policy gating, and UI state.
 */
interface TorrentEngine {

    data class Snapshot(
        val downloadId: Long,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val downloadRateBps: Long,
        val uploadRateBps: Long,
        val totalUploadedBytes: Long = 0L,
        val seeds: Int = 0,
        val peers: Int,
        val progress: Float,
        val finished: Boolean,
        val seeding: Boolean = false,
        val paused: Boolean,
        val shareRatio: Float = 0f,
    )

    data class PeerSnapshot(
        val ip: String,
        val client: String,
        val downloadRateBps: Long,
        val uploadRateBps: Long,
        val progress: Float,
    )

    data class TrackerSnapshot(
        val url: String,
        val tier: Int,
        val verified: Boolean,
    )

    data class DetailsSnapshot(
        val downloadId: Long,
        val seeds: Int,
        val peers: List<PeerSnapshot>,
        val trackers: List<TrackerSnapshot>,
        val pieceCount: Int,
        val piecesCompleted: BooleanArray,
        val shareRatio: Float,
        val uploadRateBps: Long,
        val totalUploadedBytes: Long,
        val isPrivate: Boolean,
        val sequential: Boolean,
        val magnetUri: String?,
    )

    sealed interface Source {
        data class LocalTorrent(val uri: String) : Source
        data class Magnet(val uri: String) : Source
    }

    data class Result(
        val directory: File,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val resolvedName: String? = null,
        val resolvedFiles: List<TorrentFileDescriptor> = emptyList(),
    )

    suspend fun run(
        downloadId: Long,
        source: Source,
        requestedSpeedLimitBps: Long = 0L,
        config: TorrentConfig = TorrentConfig(),
        onMetadataResolved: suspend (name: String, totalBytes: Long, pieceLength: Int, pieceCount: Int, isPrivate: Boolean, files: List<TorrentFileDescriptor>) -> Unit = { _, _, _, _, _, _ -> },
        onSnapshot: suspend (Snapshot) -> Unit,
    ): Result

    suspend fun pause(downloadId: Long)
    suspend fun resume(downloadId: Long)
    suspend fun cancel(downloadId: Long, deleteData: Boolean)
    fun setDownloadLimit(downloadId: Long, limitBps: Long)
    fun setUploadLimit(downloadId: Long, limitBps: Long)
    fun setFilePriorities(downloadId: Long, priorities: Map<Int, Int>)
    fun setSequentialDownload(downloadId: Long, enabled: Boolean)
    fun forceRecheck(downloadId: Long)
    fun forceReannounce(downloadId: Long)
    fun addTracker(downloadId: Long, trackerUrl: String): Boolean
    fun getDetailsSnapshot(downloadId: Long): DetailsSnapshot?
    fun isActive(downloadId: Long): Boolean
}

/**
 * Default libtorrent-backed implementation of [TorrentEngine] via FrostWire jlibtorrent.
 */
@Singleton
class LibTorrentEngine(
    private val context: Context,
    private val sessionManager: TorrentSessionManager,
) : TorrentEngine {

    private val handles = ConcurrentHashMap<Long, TorrentHandle>()
    private val pausedIds: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    override suspend fun run(
        downloadId: Long,
        source: TorrentEngine.Source,
        requestedSpeedLimitBps: Long,
        config: TorrentConfig,
        onMetadataResolved: suspend (name: String, totalBytes: Long, pieceLength: Int, pieceCount: Int, isPrivate: Boolean, files: List<TorrentFileDescriptor>) -> Unit,
        onSnapshot: suspend (TorrentEngine.Snapshot) -> Unit,
    ): TorrentEngine.Result {
        return withContext(Dispatchers.IO) {
            sessionManager.start()
            sessionManager.applySettings(config)

            val workDir = torrentDirectory(downloadId).apply { mkdirs() }
            var metadataNotified = false
            var seedingStartedAtMs: Long? = null
            var resolvedName: String? = null
            var resolvedFiles: List<TorrentFileDescriptor> = emptyList()
            var result: TorrentEngine.Result? = null

            try {
                val handle = add(source, workDir)
                handles[downloadId] = handle
                if (requestedSpeedLimitBps > 0L) {
                    handle.setDownloadLimit(requestedSpeedLimitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
                if (config.uploadLimitBps > 0L) {
                    handle.setUploadLimit(config.uploadLimitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
                if (config.sequentialDownload) {
                    applySequential(handle, true)
                }
                if (config.filePriorities.isNotEmpty()) {
                    applyFilePriorities(handle, config.filePriorities)
                }

                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!handle.isValid()) {
                        throw IllegalStateException("Torrent handle became invalid")
                    }

                    if (!metadataNotified) {
                        val info = runCatching { handle.torrentFile() }.getOrNull()
                        if (info != null && info.isValid()) {
                            metadataNotified = true
                            resolvedName = info.name().takeIf { it.isNotBlank() }
                            val storage = info.files()
                            resolvedFiles = buildList(info.numFiles()) {
                                for (idx in 0 until info.numFiles()) {
                                    val path = storage.fileName(idx)
                                    if (TorrentValidation.validateTorrentPath(path).isSuccess) {
                                        add(TorrentFileDescriptor(idx, path, storage.fileSize(idx).coerceAtLeast(0L)))
                                    }
                                }
                            }
                            if (config.filePriorities.isNotEmpty()) {
                                applyFilePriorities(handle, config.filePriorities)
                            }
                            if (config.sequentialDownload) {
                                applySequential(handle, true)
                            }
                            onMetadataResolved(
                                resolvedName ?: "torrent-$downloadId",
                                info.totalSize().coerceAtLeast(0L),
                                info.pieceLength(),
                                info.numPieces(),
                                info.isPrivate(),
                                resolvedFiles,
                            )
                        }
                    }

                    val status = handle.status(true)
                    val total = status.totalWanted().takeIf { it > 0L } ?: status.totalDone().coerceAtLeast(0L)
                    val done = status.totalWantedDone().coerceAtLeast(0L)
                    val uploaded = status.totalUpload().coerceAtLeast(0L)
                    val ratio = if (done > 0L) (uploaded.toDouble() / done.toDouble()).toFloat() else 0f
                    val finished = status.isFinished()
                    val snapshot = TorrentEngine.Snapshot(
                        downloadId = downloadId,
                        downloadedBytes = done,
                        totalBytes = total,
                        downloadRateBps = status.downloadRate().toLong().coerceAtLeast(0L),
                        uploadRateBps = status.uploadRate().toLong().coerceAtLeast(0L),
                        totalUploadedBytes = uploaded,
                        seeds = status.numSeeds(),
                        peers = status.numPeers(),
                        progress = status.progress().toFloat().coerceIn(0f, 1f),
                        finished = finished,
                        seeding = finished && config.seedingEnabled,
                        paused = downloadId in pausedIds,
                        shareRatio = ratio,
                    )
                    onSnapshot(snapshot)

                    if (finished) {
                        val shouldContinueSeeding = if (!config.seedingEnabled) {
                            false
                        } else {
                            val started = seedingStartedAtMs ?: System.currentTimeMillis().also { seedingStartedAtMs = it }
                            val elapsedMinutes = (System.currentTimeMillis() - started) / 60_000L
                            val ratioReached = config.maxSeedRatio > 0f && ratio >= config.maxSeedRatio
                            val timeReached = config.maxSeedMinutes > 0 && elapsedMinutes >= config.maxSeedMinutes
                            !ratioReached && !timeReached
                        }
                        if (!shouldContinueSeeding) {
                            runCatching { handle.saveResumeData() }
                            sessionManager.remove(handle)
                            handles.remove(downloadId, handle)
                            result = TorrentEngine.Result(
                                directory = workDir,
                                downloadedBytes = done,
                                totalBytes = total,
                                resolvedName = resolvedName,
                                resolvedFiles = resolvedFiles,
                            )
                            break
                        }
                    }
                    delay(POLL_INTERVAL_MS)
                }
            } catch (cancel: CancellationException) {
                handles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) {
                        runCatching { handle.saveResumeData() }
                        sessionManager.remove(handle)
                    }
                }
                throw cancel
            } catch (t: Throwable) {
                handles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) sessionManager.remove(handle)
                }
                throw t
            } finally {
                handles.remove(downloadId)
                pausedIds.remove(downloadId)
            }
            result ?: throw IllegalStateException("Torrent run ended without a result")
        }
    }

    override suspend fun pause(downloadId: Long) {
        withContext(Dispatchers.IO) {
            handles[downloadId]?.takeIf { it.isValid() }?.let { handle ->
                runCatching { handle.saveResumeData() }
                handle.pause()
                pausedIds.add(downloadId)
            }
        }
    }

    override suspend fun resume(downloadId: Long) {
        withContext(Dispatchers.IO) {
            handles[downloadId]?.takeIf { it.isValid() }?.resume()
            pausedIds.remove(downloadId)
        }
    }

    override suspend fun cancel(downloadId: Long, deleteData: Boolean) {
        withContext(Dispatchers.IO) {
            pausedIds.remove(downloadId)
            handles.remove(downloadId)?.let { handle ->
                if (handle.isValid()) sessionManager.remove(handle)
            }
            if (deleteData) torrentDirectory(downloadId).deleteRecursively()
        }
    }

    override fun setDownloadLimit(downloadId: Long, limitBps: Long) {
        val clamped = if (limitBps > 0L) limitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0
        handles[downloadId]?.takeIf { it.isValid() }?.setDownloadLimit(clamped)
    }

    override fun setUploadLimit(downloadId: Long, limitBps: Long) {
        val clamped = if (limitBps > 0L) limitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() else 0
        handles[downloadId]?.takeIf { it.isValid() }?.setUploadLimit(clamped)
    }

    override fun setFilePriorities(downloadId: Long, priorities: Map<Int, Int>) {
        handles[downloadId]?.takeIf { it.isValid() }?.let { applyFilePriorities(it, priorities) }
    }

    override fun setSequentialDownload(downloadId: Long, enabled: Boolean) {
        handles[downloadId]?.takeIf { it.isValid() }?.let { applySequential(it, enabled) }
    }

    override fun forceRecheck(downloadId: Long) {
        handles[downloadId]?.takeIf { it.isValid() }?.forceRecheck()
    }

    override fun forceReannounce(downloadId: Long) {
        handles[downloadId]?.takeIf { it.isValid() }?.forceReannounce()
    }

    override fun addTracker(downloadId: Long, trackerUrl: String): Boolean {
        val trimmed = trackerUrl.trim()
        if (trimmed.isBlank()) return false
        val handle = handles[downloadId]?.takeIf { it.isValid() } ?: return false
        return runCatching {
            handle.addTracker(AnnounceEntry(trimmed))
            true
        }.getOrDefault(false)
    }

    override fun getDetailsSnapshot(downloadId: Long): TorrentEngine.DetailsSnapshot? {
        val handle = handles[downloadId]?.takeIf { it.isValid() } ?: return null
        return runCatching {
            val status = handle.status(true)
            val info = handle.torrentFile()
            val peers = handle.peerInfo().orEmpty().map { peer ->
                TorrentEngine.PeerSnapshot(
                    ip = peer.ip().orEmpty(),
                    client = peer.client().orEmpty(),
                    downloadRateBps = peer.downSpeed().toLong().coerceAtLeast(0L),
                    uploadRateBps = peer.upSpeed().toLong().coerceAtLeast(0L),
                    progress = peer.progress().toFloat().coerceIn(0f, 1f),
                )
            }
            val trackers = handle.trackers().orEmpty().map { tr ->
                TorrentEngine.TrackerSnapshot(
                    url = tr.url().orEmpty(),
                    tier = tr.tier().toInt(),
                    verified = tr.isVerified(),
                )
            }
            val pieceField = status.pieces()
            val count = pieceField?.size() ?: (info?.numPieces() ?: 0)
            val completed = BooleanArray(count.coerceAtMost(MAX_PIECE_MAP_CELLS)) { idx ->
                if (count <= MAX_PIECE_MAP_CELLS) {
                    pieceField?.getBit(idx) == true
                } else {
                    val mappedIdx = (idx.toLong() * count / MAX_PIECE_MAP_CELLS).toInt().coerceIn(0, count - 1)
                    pieceField?.getBit(mappedIdx) == true
                }
            }
            val done = status.totalWantedDone().coerceAtLeast(0L)
            val uploaded = status.totalUpload().coerceAtLeast(0L)
            val ratio = if (done > 0L) (uploaded.toDouble() / done.toDouble()).toFloat() else 0f
            TorrentEngine.DetailsSnapshot(
                downloadId = downloadId,
                seeds = status.numSeeds(),
                peers = peers,
                trackers = trackers,
                pieceCount = count,
                piecesCompleted = completed,
                shareRatio = ratio,
                uploadRateBps = status.uploadRate().toLong().coerceAtLeast(0L),
                totalUploadedBytes = uploaded,
                isPrivate = info?.isPrivate() == true,
                sequential = status.flags().and_(TorrentFlags.SEQUENTIAL_DOWNLOAD).nonZero(),
                magnetUri = runCatching { handle.makeMagnetUri() }.getOrNull(),
            )
        }.getOrNull()
    }

    override fun isActive(downloadId: Long): Boolean = handles.containsKey(downloadId)

    private fun applyFilePriorities(handle: TorrentHandle, priorities: Map<Int, Int>) {
        val info = runCatching { handle.torrentFile() }.getOrNull() ?: return
        val count = info.numFiles()
        if (count <= 0) return
        val arr = Array(count) { idx ->
            when (priorities[idx] ?: 4) {
                0 -> Priority.IGNORE
                6 -> Priority.SIX
                7 -> Priority.SEVEN
                else -> Priority.NORMAL
            }
        }
        runCatching { handle.prioritizeFiles(arr) }
    }

    private fun applySequential(handle: TorrentHandle, enabled: Boolean) {
        runCatching {
            if (enabled) {
                handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
                // Prioritize first and last pieces for media preview readiness (TOR-06).
                val info = handle.torrentFile()
                if (info != null && info.numPieces() > 1) {
                    handle.piecePriority(0, Priority.SEVEN)
                    handle.piecePriority(info.numPieces() - 1, Priority.SEVEN)
                }
            } else {
                handle.unsetFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
            }
        }
    }

    private fun add(source: TorrentEngine.Source, workDir: File): TorrentHandle {
        return when (source) {
            is TorrentEngine.Source.LocalTorrent -> {
                val data = readSource(source.uri)
                val info = TorrentInfo(data)
                require(info.isValid()) { "Invalid torrent metadata" }
                sessionManager.download(info, workDir)
                awaitHandle { sessionManager.find(info) }
            }
            is TorrentEngine.Source.Magnet -> {
                val descriptor = TorrentValidation.parseMagnet(source.uri).getOrThrow()
                sessionManager.download(source.uri, workDir, torrent_flags_t())
                awaitHandle { findMagnetHandle(descriptor) }
            }
        }
    }

    private fun findMagnetHandle(descriptor: MagnetDescriptor): TorrentHandle? {
        val needles = listOfNotNull(descriptor.infoHashV1, descriptor.infoHashV2).map { it.lowercase() }
        return sessionManager.getTorrentHandles().firstOrNull { handle ->
            if (!handle.isValid()) return@firstOrNull false
            val magnet = runCatching { handle.makeMagnetUri().orEmpty().lowercase() }.getOrDefault("")
            needles.any { magnet.contains(it) }
        }
    }

    private fun awaitHandle(provider: () -> TorrentHandle?): TorrentHandle {
        val deadline = System.currentTimeMillis() + HANDLE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            provider()?.let { return it }
            Thread.sleep(HANDLE_POLL_MS)
        }
        throw IllegalStateException("Torrent was not accepted by libtorrent within the startup timeout")
    }

    private fun readSource(uriString: String): ByteArray {
        val uri = Uri.parse(uriString)
        val maxBytes = TorrentValidation.MAX_TORRENT_FILE_BYTES
        return if (uri.scheme.equals("file", true)) {
            val file = File(uri.path ?: error("Invalid torrent file URI"))
            if (file.length() > maxBytes.toLong()) {
                throw IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit")
            }
            file.inputStream().use { TorrentValidation.readBounded(it, maxBytes) }
        } else {
            context.contentResolver.openInputStream(uri)?.use { TorrentValidation.readBounded(it, maxBytes) }
                ?: throw IllegalArgumentException("Cannot open torrent source")
        }
    }

    private fun torrentDirectory(downloadId: Long): File = File(
        context.getExternalFilesDir(null) ?: context.filesDir,
        "downloads/torrents/$downloadId",
    )

    companion object {
        private const val POLL_INTERVAL_MS = 750L
        private const val HANDLE_POLL_MS = 100L
        private const val HANDLE_TIMEOUT_MS = 30_000L
        private const val MAX_PIECE_MAP_CELLS = 256
    }
}
