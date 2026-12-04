package com.vertex.dm.core.torrent.engine

import android.content.Context
import android.net.Uri
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.cache.CacheLocationResolver
import com.vertex.dm.core.common.cache.CacheLocationSource
import com.vertex.dm.core.torrent.model.MagnetDescriptor
import com.vertex.dm.core.torrent.model.SeedConfig
import com.vertex.dm.core.torrent.model.SeedLimits
import com.vertex.dm.core.torrent.validation.TorrentValidation
import com.frostwire.jlibtorrent.AddTorrentParams
import com.frostwire.jlibtorrent.AlertListener
import com.frostwire.jlibtorrent.AnnounceEntry
import com.frostwire.jlibtorrent.Priority
import com.frostwire.jlibtorrent.TorrentHandle
import com.frostwire.jlibtorrent.TorrentInfo
import com.frostwire.jlibtorrent.alerts.Alert
import com.frostwire.jlibtorrent.alerts.AlertType
import com.frostwire.jlibtorrent.alerts.SaveResumeDataAlert
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
 *
 * Seeding lives apart from downloading: [run] returns as soon as the files
 * are complete so the caller can export them, and [seed] re-adds the torrent
 * from the working directory afterwards. Seeding therefore keeps a second
 * copy of the data in the working directory until it stops; the exported
 * copy is unaffected. Seeding is off by default.
 *
 * Resume data is saved as `resume.dat` in the torrent working directory:
 * periodically while running, on pause, and once at finish. A missing or
 * corrupt file is ignored by libtorrent, which then re-checks the files.
 */
@Singleton
class TorrentEngine(
    private val context: Context,
    private val sessionManager: TorrentSessionManager,
    private val cacheLocation: CacheLocationSource? = null,
    private val resumeStore: TorrentResumeStore = TorrentResumeStore(),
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
        val uploadedBytes: Long = 0L,
        val files: List<FileProgress> = emptyList(),
        val metadata: com.vertex.dm.core.torrent.model.TorrentMetadata? = null,
    )

    data class FileProgress(
        val index: Int,
        val sizeBytes: Long,
        val doneBytes: Long,
    )

    data class SeedSnapshot(
        val downloadId: Long,
        val uploadRateBps: Long,
        val uploadedBytes: Long,
        val downloadedBytes: Long,
        val ratio: Double?,
        val seedingDurationSeconds: Long,
        val peers: Int,
    )

    enum class SeedEndReason { STOPPED, LIMIT_REACHED }

    data class SeedResult(
        val downloadId: Long,
        val reason: SeedEndReason,
    )

    private val handles = ConcurrentHashMap<Long, TorrentHandle>()
    private val seedHandles = ConcurrentHashMap<Long, TorrentHandle>()
    private val stopSeedIds = ConcurrentHashMap.newKeySet<Long>()

    // libtorrent reports no paused member in its status snapshot, and this
    // engine is the only caller of handle.pause(), so it tracks the paused
    // set itself. Resume is a fresh run() via the queue, not handle.resume():
    // pause cancels the run job, so no live handle survives to resume.
    private val pausedIds = ConcurrentHashMap.newKeySet<Long>()

    private val seedingInternal = MutableStateFlow<Map<Long, SeedSnapshot>>(emptyMap())
    val seeding: StateFlow<Map<Long, SeedSnapshot>> = seedingInternal.asStateFlow()

    @Volatile
    private var lastResumeSaveMs: Long = 0L

    @Volatile
    private var torrentProxy: ProxySettings = ProxySettings()

    @Volatile
    private var torrentDhtEnabled: Boolean = true

    @Volatile
    private var torrentUploadLimitBps: Long = 0L

    /**
     * Applies the user's proxy / DHT / upload-limit settings to the
     * libtorrent session (live, or remembered for the next session start).
     * Called by the engine with the current config before a torrent runs.
     */
    fun applySessionSettings(proxy: ProxySettings, dhtEnabled: Boolean, uploadLimitBps: Long) {
        torrentProxy = proxy
        torrentDhtEnabled = dhtEnabled
        torrentUploadLimitBps = uploadLimitBps
        sessionManager.applyTorrentSettings(proxy, dhtEnabled, uploadLimitBps)
    }

    private fun applyStoredSessionSettings() {
        sessionManager.applyTorrentSettings(torrentProxy, torrentDhtEnabled, torrentUploadLimitBps)
    }

    suspend fun run(
        downloadId: Long,
        source: Source,
        requestedSpeedLimitBps: Long = 0L,
        filePriorities: Array<Priority>? = null,
        extraTrackers: List<String> = emptyList(),
        resumeFile: File? = null,
        onSnapshot: suspend (Snapshot) -> Unit,
    ): Result {
        return withContext(Dispatchers.IO) {
            sessionManager.start()
            applyStoredSessionSettings()

            val workDir = torrentDirectory(downloadId).apply { mkdirs() }
            val resumeListener = resumeListener(workDir)
            sessionManager.addListener(resumeListener)
            var lastSaveMs = 0L
            var seenMetadata: com.vertex.dm.core.torrent.model.TorrentMetadata? = null

            var result: Result? = null
            try {
                val handle = add(source, workDir, filePriorities, resumeFile)
                handles[downloadId] = handle
                if (requestedSpeedLimitBps > 0L) {
                    handle.setDownloadLimit(requestedSpeedLimitBps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
                if (source is Source.LocalTorrent) {
                    applyExtraTrackers(handle, extraTrackers)
                } else {
                    // Magnet metadata arrives later; apply selection and
                    // trackers once the torrent file is known.
                    launch { awaitMetadataAndApply(handle, filePriorities, extraTrackers) }
                }

                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!handle.isValid()) {
                        throw IllegalStateException("Torrent handle became invalid")
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastSaveMs >= RESUME_SAVE_INTERVAL_MS && handle.needSaveResumeData()) {
                        lastSaveMs = now
                        runCatching { handle.saveResumeData() }
                    }
                    val status = handle.status(true)
                    val total = status.totalWanted().takeIf { it > 0L } ?: status.totalDone().coerceAtLeast(0L)
                    val done = status.totalWantedDone().coerceAtLeast(0L)
                    if (seenMetadata == null) {
                        seenMetadata = runCatching { handle.torrentFile() }
                            .getOrNull()
                            ?.takeIf { it.isValid() }
                            ?.let { metadataOf(it) }
                    }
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
                        uploadedBytes = status.totalPayloadUpload().coerceAtLeast(0L),
                        files = fileProgressOf(handle),
                        metadata = seenMetadata,
                    )
                    onSnapshot(snapshot)
                    if (snapshot.finished) {
                        // One last resume snapshot so a later seed re-add
                        // skips the re-check; best effort, bounded wait.
                        requestResumeSave(handle)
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
                sessionManager.removeListener(resumeListener)
            }
            result ?: throw IllegalStateException("Torrent run ended without a result")
        }
    }

    /**
     * Seeds a finished torrent from its working directory until stopped or
     * a configured limit is reached. The caller exports the files first;
     * this keeps uploading the working-directory copy.
     */
    suspend fun seed(
        downloadId: Long,
        source: Source,
        seedConfig: SeedConfig,
        onSnapshot: suspend (SeedSnapshot) -> Unit,
    ): SeedResult {
        require(seedConfig.enabled) { "Seeding is disabled for this torrent" }
        return withContext(Dispatchers.IO) {
            sessionManager.start()
            applyStoredSessionSettings()
            stopSeedIds.remove(downloadId)

            val workDir = torrentDirectory(downloadId).apply { mkdirs() }
            val resumeListener = resumeListener(workDir)
            sessionManager.addListener(resumeListener)
            var lastSaveMs = 0L
            var reason = SeedEndReason.STOPPED
            try {
                val resumeFile = resumeStore.load(workDir)?.let { resumeStore.fileFor(workDir) }
                val handle = when (source) {
                    is Source.LocalTorrent -> {
                        val data = readSource(source.uri)
                        TorrentValidation.validateTorrentSize(data.size).getOrThrow()
                        val info = TorrentInfo(data)
                        require(info.isValid()) { "Invalid torrent metadata" }
                        sessionManager.download(info, workDir, resumeFile, null)
                        awaitHandle { sessionManager.find(info) }
                    }
                    is Source.Magnet -> {
                        TorrentValidation.parseMagnet(source.uri).getOrThrow()
                        sessionManager.download(source.uri, workDir, com.frostwire.jlibtorrent.swig.torrent_flags_t())
                        val descriptor = TorrentValidation.parseMagnet(source.uri).getOrThrow()
                        awaitHandle { findMagnetHandle(descriptor) }
                    }
                }
                seedHandles[downloadId] = handle
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (stopSeedIds.contains(downloadId)) break
                    if (!handle.isValid()) {
                        throw IllegalStateException("Torrent handle became invalid")
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastSaveMs >= RESUME_SAVE_INTERVAL_MS && handle.needSaveResumeData()) {
                        lastSaveMs = now
                        runCatching { handle.saveResumeData() }
                    }
                    val status = handle.status(true)
                    val uploaded = status.totalPayloadUpload().coerceAtLeast(0L)
                    val downloaded = status.totalPayloadDownload().coerceAtLeast(0L)
                    // Ratio is against the torrent's total size, not the
                    // bytes downloaded in this session: a re-added pure
                    // seed has downloaded ~0 here, so the old denominator
                    // made the ratio branch unreachable.
                    val totalSize = status.totalWanted().coerceAtLeast(0L)
                    val snapshot = SeedSnapshot(
                        downloadId = downloadId,
                        uploadRateBps = status.uploadRate().toLong().coerceAtLeast(0L),
                        uploadedBytes = uploaded,
                        downloadedBytes = downloaded,
                        ratio = SeedLimits.ratioAgainstTotal(uploaded, totalSize),
                        seedingDurationSeconds = status.seedingDuration().coerceAtLeast(0L),
                        peers = status.numPeers(),
                    )
                    seedingInternal.update { it + (downloadId to snapshot) }
                    onSnapshot(snapshot)
                    if (SeedLimits.shouldStopForTotal(
                            uploadedPayloadBytes = uploaded,
                            totalSizeBytes = totalSize,
                            seedingDurationSeconds = snapshot.seedingDurationSeconds,
                            ratioLimit = seedConfig.ratioLimit,
                            timeLimitMinutes = seedConfig.timeLimitMinutes,
                        )
                    ) {
                        reason = SeedEndReason.LIMIT_REACHED
                        break
                    }
                    delay(SEED_POLL_INTERVAL_MS)
                }
            } catch (cancel: CancellationException) {
                seedHandles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) sessionManager.remove(handle)
                }
                throw cancel
            } catch (t: Throwable) {
                seedHandles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) sessionManager.remove(handle)
                }
                throw t
            } finally {
                seedHandles.remove(downloadId)?.let { handle ->
                    if (handle.isValid()) sessionManager.remove(handle)
                }
                stopSeedIds.remove(downloadId)
                seedingInternal.update { it - downloadId }
                sessionManager.removeListener(resumeListener)
            }
            SeedResult(downloadId, reason)
        }
    }

    fun stopSeeding(downloadId: Long) {
        stopSeedIds.add(downloadId)
        seedHandles.remove(downloadId)?.let { handle ->
            if (handle.isValid()) runCatching { sessionManager.remove(handle) }
        }
    }

    fun isSeeding(downloadId: Long): Boolean = seedHandles.containsKey(downloadId)

    suspend fun pause(downloadId: Long) = withContext(Dispatchers.IO) {
        handles[downloadId]?.takeIf { it.isValid() }?.let {
            runCatching { it.saveResumeData() }
            it.pause()
            pausedIds.add(downloadId)
        }
    }

    suspend fun cancel(downloadId: Long, deleteData: Boolean) = withContext(Dispatchers.IO) {
        stopSeeding(downloadId)
        handles.remove(downloadId)?.let { handle ->
            if (handle.isValid()) sessionManager.remove(handle)
        }
        pausedIds.remove(downloadId)
        if (deleteData) torrentDirectory(downloadId).deleteRecursively()
    }

    fun isActive(downloadId: Long): Boolean = handles.containsKey(downloadId)

    /** Live per-file progress for the details screen; empty when unavailable. */
    fun fileProgress(downloadId: Long): List<FileProgress> {
        val handle = handles[downloadId] ?: seedHandles[downloadId] ?: return emptyList()
        if (!handle.isValid()) return emptyList()
        return runCatching { fileProgressOf(handle) }.getOrDefault(emptyList())
    }

    /** Applies a new file selection to a running torrent. */
    fun setFilePriorities(downloadId: Long, priorities: Array<Priority>): Boolean {
        val handle = handles[downloadId] ?: return false
        if (!handle.isValid()) return false
        return runCatching { handle.prioritizeFiles(priorities) }.isSuccess
    }

    /** Adds one validated tracker to a running torrent. */
    fun addTracker(downloadId: Long, url: String): kotlin.Result<Unit> = runCatching {
        TorrentValidation.validateTrackerUrl(url).getOrThrow()
        val handle = handles[downloadId] ?: seedHandles[downloadId]
            ?: throw IllegalStateException("Torrent is not active")
        require(handle.isValid()) { "Torrent handle became invalid" }
        handle.addTracker(AnnounceEntry(url.trim()))
    }

    /**
     * Removes a tracker from a running torrent (live handle) and reports
     * whether it was present. Persistence of the removal is the caller's
     * job: the stored tracker list lives in the torrent metadata row.
     */
    fun removeTracker(downloadId: Long, url: String): Boolean {
        val handle = handles[downloadId] ?: seedHandles[downloadId] ?: return false
        if (!handle.isValid()) return false
        val normalized = url.trim()
        val current = runCatching { handle.trackers().map { it.url() } }.getOrNull()
            ?: return false
        val remaining = current.filter { !it.equals(normalized, ignoreCase = true) }
        if (remaining.size == current.size) return false
        return runCatching {
            handle.replaceTrackers(remaining.map { AnnounceEntry(it) })
            true
        }.getOrDefault(false)
    }

    /** Tracker URLs libtorrent currently knows for this torrent, if active. */
    fun trackers(downloadId: Long): List<String> {
        val handle = handles[downloadId] ?: seedHandles[downloadId] ?: return emptyList()
        if (!handle.isValid()) return emptyList()
        return runCatching { handle.trackers().map { it.url() }.filter { it.isNotBlank() } }
            .getOrDefault(emptyList())
    }

    fun resumeFileFor(downloadId: Long): File = resumeStore.fileFor(torrentDirectory(downloadId))

    /** The resume file only when it passes the store's size/readability gate. */
    fun validatedResumeFile(downloadId: Long): File? {
        val workDir = torrentDirectory(downloadId)
        return resumeStore.load(workDir)?.let { resumeStore.fileFor(workDir) }
    }

    fun workDirectory(downloadId: Long): File = torrentDirectory(downloadId)

    private fun metadataOf(info: TorrentInfo): com.vertex.dm.core.torrent.model.TorrentMetadata? {
        val v1 = runCatching { info.infoHashV1()?.toHex() }.getOrNull()
        val v2 = runCatching { info.infoHashV2()?.toHex() }.getOrNull()
        if (v1 == null && v2 == null) return null
        val count = info.numFiles()
        if (count < 0 || count > TorrentValidation.MAX_FILES) return null
        val storage = info.files()
        val files = buildList(count) {
            for (index in 0 until count) {
                val path = storage.fileName(index)
                if (TorrentValidation.validateTorrentPath(path).isFailure) {
                    throw IllegalArgumentException("Unsafe torrent file path: $path")
                }
                val size = storage.fileSize(index)
                if (size < 0) return null
                add(com.vertex.dm.core.torrent.model.TorrentFileDescriptor(index, path, size))
            }
        }
        return com.vertex.dm.core.torrent.model.TorrentMetadata(
            name = info.name().takeIf { it.isNotBlank() } ?: "torrent",
            totalSizeBytes = info.totalSize().coerceAtLeast(0L),
            fileCount = count,
            pieceLengthBytes = info.pieceLength(),
            pieceCount = info.numPieces(),
            infoHashV1 = v1,
            infoHashV2 = v2,
            isPrivate = info.isPrivate(),
            trackers = info.trackers().map { it.url() }.filter { it.isNotBlank() }.distinct(),
            files = files,
        )
    }

    private fun fileProgressOf(handle: TorrentHandle): List<FileProgress> {
        val info = runCatching { handle.torrentFile() }.getOrNull() ?: return emptyList()
        if (!info.isValid()) return emptyList()
        val count = info.numFiles()
        if (count <= 0 || count > MAX_FILE_PROGRESS_FILES) return emptyList()
        val done = runCatching { handle.fileProgress() }.getOrNull() ?: return emptyList()
        val storage = info.files()
        return (0 until count).map { index ->
            FileProgress(
                index = index,
                sizeBytes = runCatching { storage.fileSize(index) }.getOrDefault(0L).coerceAtLeast(0L),
                doneBytes = done.getOrNull(index)?.coerceAtLeast(0L) ?: 0L,
            )
        }
    }

    private fun applyExtraTrackers(handle: TorrentHandle, trackers: List<String>) {
        trackers.forEach { url ->
            runCatching {
                TorrentValidation.validateTrackerUrl(url).getOrThrow()
                handle.addTracker(AnnounceEntry(url.trim()))
            }
        }
    }

    private suspend fun awaitMetadataAndApply(
        handle: TorrentHandle,
        filePriorities: Array<Priority>?,
        extraTrackers: List<String>,
    ) {
        val deadline = System.currentTimeMillis() + METADATA_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            val info = runCatching { handle.torrentFile() }.getOrNull()
            if (info != null && info.isValid()) {
                if (filePriorities != null) {
                    runCatching { handle.prioritizeFiles(filePriorities) }
                }
                applyExtraTrackers(handle, extraTrackers)
                return
            }
            delay(HANDLE_POLL_MS)
        }
    }

    private fun resumeListener(workDir: File): AlertListener {
        return object : AlertListener {
            override fun types(): IntArray = intArrayOf(
                AlertType.SAVE_RESUME_DATA.swig(),
                AlertType.SAVE_RESUME_DATA_FAILED.swig(),
            )

            override fun alert(alert: Alert<*>) {
                val saveAlert = alert as? SaveResumeDataAlert ?: return
                runCatching {
                    val bytes = AddTorrentParams.writeResumeData(saveAlert.params()).bencode()
                    if (resumeStore.save(workDir, bytes)) {
                        lastResumeSaveMs = System.currentTimeMillis()
                    }
                }
            }
        }
    }

    private suspend fun requestResumeSave(handle: TorrentHandle) {
        val requestedAt = System.currentTimeMillis()
        runCatching { handle.saveResumeData() }
        val deadline = requestedAt + RESUME_SAVE_WAIT_MS
        while (System.currentTimeMillis() < deadline && lastResumeSaveMs < requestedAt) {
            delay(50)
        }
    }

    private suspend fun add(
        source: Source,
        workDir: File,
        filePriorities: Array<Priority>?,
        resumeFile: File?,
    ): TorrentHandle {
        return when (source) {
            is Source.LocalTorrent -> {
                val data = readSource(source.uri)
                TorrentValidation.validateTorrentSize(data.size).getOrThrow()
                val info = TorrentInfo(data)
                require(info.isValid()) { "Invalid torrent metadata" }
                if (filePriorities != null || resumeFile?.isFile == true) {
                    sessionManager.download(info, workDir, resumeFile, filePriorities)
                } else {
                    sessionManager.download(info, workDir)
                }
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

    private suspend fun awaitHandle(provider: () -> TorrentHandle?): TorrentHandle {
        val deadline = System.currentTimeMillis() + HANDLE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            provider()?.let { return it }
            delay(HANDLE_POLL_MS)
        }
        throw IllegalStateException("Torrent was not accepted by libtorrent within the startup timeout")
    }

    private fun readSource(uriString: String): ByteArray {
        val uri = Uri.parse(uriString)
        return if (uri.scheme.equals("file", true)) {
            val file = File(uri.path ?: error("Invalid torrent file URI"))
            // Size first: a huge file is rejected without being read.
            val length = file.length()
            if (length > TorrentValidation.MAX_TORRENT_FILE_BYTES) {
                throw IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit")
            }
            if (length >= 0) {
                file.inputStream().use { readCapped(it) }
            } else {
                file.readBytes()
            }
        } else {
            // Prefer the provider-reported size, then stream with a hard cap
            // so an oversized source is rejected without full materialisation.
            val reportedSize = runCatching {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
            }.getOrNull()
            if (reportedSize != null && reportedSize > TorrentValidation.MAX_TORRENT_FILE_BYTES) {
                throw IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit")
            }
            context.contentResolver.openInputStream(uri)?.use { readCapped(it) }
                ?: throw IllegalArgumentException("Cannot open torrent source")
        }
    }

    /** Streams at most 16 MiB; throws instead of materialising an oversized source. */
    private fun readCapped(input: java.io.InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > TorrentValidation.MAX_TORRENT_FILE_BYTES) {
                throw IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    /**
     * Torrent work directory (in-progress data + `resume.dat`). Under the
     * user's chosen cache location when a [CacheLocationSource] is wired in;
     * otherwise the pre-1.12.3 location. Like the chunk temp dirs, an entry
     * that already exists under a previous location is returned as-is, so a
     * torrent started before a switch keeps working where it lives.
     */
    private fun torrentDirectory(downloadId: Long): File {
        val source = cacheLocation
            ?: return File(
                context.getExternalFilesDir(null) ?: context.filesDir,
                "downloads/torrents/$downloadId",
            )
        return CacheLocationResolver.entryDir(
            source.torrentRoot(),
            source.allTorrentRoots().filter { it != source.torrentRoot() },
            downloadId,
        )
    }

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
        private const val SEED_POLL_INTERVAL_MS = 1_000L
        private const val HANDLE_POLL_MS = 100L
        private const val HANDLE_TIMEOUT_MS = 30_000L
        private const val METADATA_TIMEOUT_MS = 60_000L
        private const val RESUME_SAVE_INTERVAL_MS = 30_000L
        private const val RESUME_SAVE_WAIT_MS = 2_000L
        private const val MAX_FILE_PROGRESS_FILES = 512
    }
}
