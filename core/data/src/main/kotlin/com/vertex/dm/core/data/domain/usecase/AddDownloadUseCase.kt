package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.DownloadKind
import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.util.UrlValidator
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.storage.FileNameParser
import com.vertex.dm.core.storage.MimeTypeMapper
import com.vertex.dm.core.storage.StorageManager
import javax.inject.Inject

/**
 * Creates a new download.
 *
 * Responsibilities beyond insertion:
 * - normalize + validate the URL,
 * - probe the link (cheap GET range request) for filename/size/MIME,
 * - sanitize the final file name and infer extension from MIME,
 * - block duplicate active downloads of the same URL,
 * - enforce the file-exists reaction: with the ASK policy and a colliding
 *   destination, returns [Result.FileExists] so the UI can ask the user;
 *   the resolved choice is then persisted per-download.
 */
class AddDownloadUseCase @Inject constructor(
    private val repository: DownloadRepository,
    private val linkProber: LinkProber,
    private val serviceController: DownloadServiceController,
    private val settings: SettingsRepository,
    private val storageManager: StorageManager,
    private val addTorrentFoundation: AddTorrentFoundationUseCase,
) {

    sealed interface Result {
        data class Success(val downloadId: Long) : Result
        data object DuplicateActive : Result
        data class InvalidUrl(val url: String) : Result
        data class ProbeFailed(val message: String) : Result
        data class FileExists(val fileName: String) : Result
    }

    suspend operator fun invoke(request: AddDownloadRequest): Result {
        val url = UrlValidator.normalize(request.url)
            ?: return Result.InvalidUrl(request.url)

        repository.findActiveByUrl(url)?.let { return Result.DuplicateActive }
        // Detect duplicates across completed/failed history as well. The UI can
        // offer a deliberate re-download rather than silently creating another row.
        repository.findAnyByUrl(url)?.let { existing ->
            if (existing.status == DownloadStatus.COMPLETED) return Result.DuplicateActive
        }

        val prefs = settings.current()
        if (prefs.blockCleartextHttp && url.startsWith("http://", ignoreCase = true)) {
            return Result.ProbeFailed("Cleartext HTTP downloads are blocked by security settings")
        }

        val isMagnet = url.startsWith("magnet:", ignoreCase = true)
        if (isMagnet) {
            return when (
                val result = addTorrentFoundation.importMagnet(
                    magnetUri = url,
                    saveLocationTreeUri = request.saveLocationTreeUri,
                )
            ) {
                is AddTorrentFoundationUseCase.Result.MagnetSuccess -> {
                    if (request.autoStart) {
                        repository.resume(result.downloadId)
                    }
                    Result.Success(result.downloadId)
                }

                is AddTorrentFoundationUseCase.Result.LocalSuccess -> {
                    if (request.autoStart) {
                        repository.resume(result.downloadId)
                    }
                    Result.Success(result.downloadId)
                }

                is AddTorrentFoundationUseCase.Result.Duplicate -> Result.DuplicateActive
                is AddTorrentFoundationUseCase.Result.Invalid -> Result.InvalidUrl(url)
            }
        }

        var detectedKind = request.kind ?: when {
            url.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8") -> DownloadKind.HLS
            url.substringBefore('?').substringBefore('#').lowercase().endsWith(".mpd") -> DownloadKind.DASH
            else -> DownloadKind.DIRECT
        }
        val isFtp = url.startsWith("ftp://", ignoreCase = true) || url.startsWith("ftps://", ignoreCase = true)
        // Stream manifests and FTP links skip HTTP probing.
        val info = if (detectedKind == DownloadKind.DIRECT && !isFtp) {
            linkProber.probe(url, request.userAgent, headers = request.headers).getOrNull()
        } else null
        if (detectedKind == DownloadKind.DIRECT) {
            detectedKind = when (info?.mimeType?.lowercase()) {
                "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl" -> DownloadKind.HLS
                "application/dash+xml" -> DownloadKind.DASH
                else -> DownloadKind.DIRECT
            }
        }
        if (prefs.doNotDownloadWebPages &&
            (info?.mimeType?.equals("text/html", ignoreCase = true) == true ||
                info?.mimeType?.equals("application/xhtml+xml", ignoreCase = true) == true)
        ) {
            return Result.ProbeFailed("Web pages are blocked by the download settings")
        }

        // Auto-import remote .torrent URLs when detected by extension or MIME type (TOR-02, PROTO-06).
        val looksLikeRemoteTorrent = !isFtp &&
            (url.substringBefore('?').substringBefore('#').lowercase().endsWith(".torrent") ||
                info?.mimeType?.equals("application/x-bittorrent", ignoreCase = true) == true)
        if (looksLikeRemoteTorrent) {
            val torrentBytes = runCatching {
                val conn = java.net.URL(info?.finalUrl ?: url).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = prefs.connectTimeoutSeconds * 1_000
                conn.readTimeout = prefs.readTimeoutSeconds * 1_000
                request.userAgent?.let { conn.setRequestProperty("User-Agent", it) }
                request.headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                conn.inputStream.use {
                    com.vertex.dm.core.torrent.validation.TorrentValidation.readBounded(it)
                }
            }.getOrNull()
            if (torrentBytes != null) {
                return when (
                    val res = addTorrentFoundation.importTorrent(
                        data = torrentBytes,
                        sourceUri = url,
                        saveLocationTreeUri = request.saveLocationTreeUri,
                    )
                ) {
                    is AddTorrentFoundationUseCase.Result.LocalSuccess -> {
                        if (request.autoStart) repository.resume(res.downloadId)
                        Result.Success(res.downloadId)
                    }
                    is AddTorrentFoundationUseCase.Result.Duplicate -> Result.DuplicateActive
                    is AddTorrentFoundationUseCase.Result.Invalid -> Result.ProbeFailed(res.message)
                    is AddTorrentFoundationUseCase.Result.MagnetSuccess -> Result.Success(res.downloadId)
                }
            }
        }

        val torrentDisplayName = if (detectedKind == DownloadKind.TORRENT && isMagnet) {
            com.vertex.dm.core.torrent.validation.TorrentValidation.parseMagnet(url)
                .getOrNull()?.displayName
        } else null
        val streamDefaultName = when (detectedKind) {
            DownloadKind.HLS -> "video.ts"
            DownloadKind.DASH -> "video.mp4"
            DownloadKind.TORRENT -> torrentDisplayName ?: "torrent-download"
            DownloadKind.DIRECT -> null
        }
        val fileName = FileNameParser.resolve(
            userInput = request.fileName ?: streamDefaultName,
            contentDispositionName = info?.fileName,
            urlSegment = UrlValidator.lastPathSegment(url),
            mimeType = info?.mimeType,
        )

        val mime = info?.mimeType ?: if (detectedKind == DownloadKind.TORRENT) {
            "application/x-bittorrent"
        } else {
            MimeTypeMapper.mimeForFileName(fileName)
        }
        val category = request.category
            ?: MimeTypeMapper.resolveCategory(fileName, mime)

        // File-exists reaction. A concrete per-download policy (from the
        // conflict dialog) wins; otherwise the global setting applies.
        val effectivePolicy = request.conflictPolicy
            ?: prefs.filenameConflictPolicy
        if (effectivePolicy == ConflictPolicy.ASK && request.conflictPolicy == null) {
            val target = storageManager.resolveTarget(
                fileName = fileName,
                mimeType = mime,
                category = category,
                saveLocationTreeUri = request.saveLocationTreeUri,
            )
            if (storageManager.targetExists(target)) {
                return Result.FileExists(fileName)
            }
        }

        val enriched = request.copy(
            url = url,
            kind = detectedKind,
            fileName = fileName,
            category = category,
            mimeType = mime,
            lastModified = info?.lastModified,
            checksumAlgorithm = request.checksumAlgorithm ?: info?.digestAlgorithm,
            expectedChecksum = request.expectedChecksum ?: info?.digestValue,
            conflictPolicy = request.conflictPolicy ?: effectivePolicy.takeIf {
                it != ConflictPolicy.ASK
            },
        )

        return try {
            val id = repository.add(enriched)
            if (request.autoStart) serviceController.ensureServiceRunning()
            Result.Success(id)
        } catch (e: Exception) {
            Result.ProbeFailed(e.message ?: "Could not add download")
        }
    }

    /**
     * Transactional batch enqueue for 100+ links without per-item blocking HTTP probes
     * or engine stampede (QUEUE-05, DEF-009).
     */
    suspend fun invokeBulk(requests: List<AddDownloadRequest>): Int {
        if (requests.isEmpty()) return 0
        val prefs = settings.current()
        val directBatch = mutableListOf<AddDownloadRequest>()
        var added = 0
        for (req in requests) {
            val url = UrlValidator.normalize(req.url) ?: continue
            if (prefs.blockCleartextHttp && url.startsWith("http://", ignoreCase = true)) continue
            if (url.startsWith("magnet:", ignoreCase = true)) {
                val res = addTorrentFoundation.importMagnet(url, req.saveLocationTreeUri)
                if (res is AddTorrentFoundationUseCase.Result.MagnetSuccess) {
                    if (req.autoStart) repository.resume(res.downloadId)
                    added++
                }
                continue
            }
            val pathLower = url.substringBefore('?').substringBefore('#').lowercase()
            val kind = req.kind ?: when {
                pathLower.endsWith(".m3u8") -> DownloadKind.HLS
                pathLower.endsWith(".mpd") -> DownloadKind.DASH
                else -> DownloadKind.DIRECT
            }
            val fileName = FileNameParser.resolve(
                userInput = req.fileName,
                contentDispositionName = null,
                urlSegment = UrlValidator.lastPathSegment(url),
                mimeType = req.mimeType,
            )
            val mime = req.mimeType ?: MimeTypeMapper.mimeForFileName(fileName)
            val category = req.category ?: MimeTypeMapper.resolveCategory(fileName, mime)
            directBatch += req.copy(
                url = url,
                kind = kind,
                fileName = fileName,
                mimeType = mime,
                category = category,
                conflictPolicy = req.conflictPolicy ?: ConflictPolicy.AUTO_RENAME,
            )
        }
        if (directBatch.isNotEmpty()) {
            added += repository.addBulk(directBatch).size
        }
        return added
    }
}
