package com.vertex.dm.core.torrent.engine

import android.content.Context
import android.net.Uri
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.validation.TorrentValidation
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

/**
 * F2 BitTorrent execution boundary.
 *
 * libtorrent owns trackers, DHT, PEX, peer connections, piece selection and
 * SHA-1/SHA-256 verification. Vertex owns lifecycle, persistence and UI state.
 * No native jlibtorrent objects escape this boundary.
 */
@Singleton
class TorrentEngine(
    private val context: Context,
    private val sessionManager: TorrentSessionManager,
) {
    data class Snapshot(
        val downloadId: Long,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val downloadRateBps: Long,
        val uploadRateBps: Long,
        val peers: Int,
        val progress: Float,
        val finished: Boolean,
        val paused: Boolean,
    )

    private val handles = ConcurrentHashMap<Long, TorrentHandle>()

    // libtorrent reports no paused member in its status snapshot, and this
    // engine is the only caller of handle.pause()/resume(), so it tracks
    // the paused set itself.
    private val pausedIds = ConcurrentHashMap.newKeySet<Long>()

    suspend fun run(
        downloadId: Long,
        source: Source,
        requestedSpeedLimitBps: Long = 0L,
        onSnapshot: suspend (Snapshot) -> Unit,
    ): Result {
        return withContext(Dispatchers.IO) {
            sessionManager.start()
            sessionManager.startDht()

            val workDir = File(
                context.getExternalFilesDir(null) ?: context.filesDir,
                "downloads/torrents/$downloadId",
            ).apply { mkdirs() }

            var result: Result? = null
            try {
                val handle = add(source, workDir)
                handles[downloadId] = handle
                if (requestedSpeedLimitBps > 0L) {
                    handle.setDownloadLimit(requestedSpeedLimitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }

                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!handle.isValid()) {
                        throw IllegalStateException("Torrent handle became invalid")
                    }
                    val status = handle.status(true)
                    val total = status.totalWanted().takeIf { it > 0L } ?: status.totalDone().coerceAtLeast(0L)
                    val done = status.totalWantedDone().coerceAtLeast(0L)
                    val snapshot = Snapshot(
                        downloadId = downloadId,
                        downloadedBytes = done,
                        totalBytes = total,
                        downloadRateBps = status.downloadRate().toLong().coerceAtLeast(0L),
                        uploadRateBps = status.uploadRate().toLong().coerceAtLeast(0L),
                        peers = status.numPeers(),
                        progress = status.progress().toFloat().coerceIn(0f, 1f),
                        finished = status.isFinished(),
                        paused = pausedIds.contains(downloadId),
                    )
                    onSnapshot(snapshot)
                    if (snapshot.finished) {
                        // Release native torrent resources before the directory is exported.
                        // libtorrent may otherwise retain file descriptors while SAF moves/copies data.
                        sessionManager.remove(handle)
                        handles.remove(downloadId, handle)
                        result = Result(
                            directory = workDir,
                            downloadedBytes = done,
                            totalBytes = total,
                        )
                        break
                    }
                    delay(POLL_INTERVAL_MS)
                }
            } catch (cancel: CancellationException) {
                handles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) sessionManager.remove(handle)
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

    suspend fun pause(downloadId: Long) = withContext(Dispatchers.IO) {
        handles[downloadId]?.takeIf { it.isValid() }?.let {
            it.pause()
            pausedIds.add(downloadId)
        }
    }

    suspend fun resume(downloadId: Long) = withContext(Dispatchers.IO) {
        handles[downloadId]?.takeIf { it.isValid() }?.let {
            it.resume()
            pausedIds.remove(downloadId)
        }
    }

    suspend fun cancel(downloadId: Long, deleteData: Boolean) = withContext(Dispatchers.IO) {
        handles.remove(downloadId)?.let { handle ->
            if (handle.isValid()) sessionManager.remove(handle)
        }
        pausedIds.remove(downloadId)
        if (deleteData) torrentDirectory(downloadId).deleteRecursively()
    }

    fun isActive(downloadId: Long): Boolean = handles.containsKey(downloadId)

    private fun add(source: Source, workDir: File): TorrentHandle {
        return when (source) {
            is Source.LocalTorrent -> {
                val data = readSource(source.uri)
                TorrentValidation.validateTorrentSize(data.size).getOrThrow()
                val info = TorrentInfo(data)
                require(info.isValid()) { "Invalid torrent metadata" }
                sessionManager.download(info, workDir)
                awaitHandle { sessionManager.find(info) }
            }
            is Source.Magnet -> {
                TorrentValidation.parseMagnet(source.uri).getOrThrow()
                sessionManager.download(source.uri, workDir, com.frostwire.jlibtorrent.swig.torrent_flags_t())
                val descriptor = TorrentValidation.parseMagnet(source.uri).getOrThrow()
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
        return if (uri.scheme.equals("file", true)) {
            File(uri.path ?: error("Invalid torrent file URI")).readBytes()
        } else {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalArgumentException("Cannot open torrent source")
        }
    }

    private fun torrentDirectory(downloadId: Long): File = File(
        context.getExternalFilesDir(null) ?: context.filesDir,
        "downloads/torrents/$downloadId",
    )

    sealed interface Source {
        data class LocalTorrent(val uri: String) : Source
        data class Magnet(val uri: String) : Source
    }

    data class Result(
        val directory: File,
        val downloadedBytes: Long,
        val totalBytes: Long,
    )

    companion object {
        private const val POLL_INTERVAL_MS = 750L
        private const val HANDLE_POLL_MS = 100L
        private const val HANDLE_TIMEOUT_MS = 30_000L
    }
}
