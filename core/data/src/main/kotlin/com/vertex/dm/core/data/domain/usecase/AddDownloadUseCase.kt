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

        val isMagnet = url.startsWith("magnet:", ignoreCase = true)
        var detectedKind = request.kind ?: when {
            isMagnet -> DownloadKind.TORRENT
            url.substringBefore('?').substringBefore('#').lowercase().endsWith(".m3u8") -> DownloadKind.HLS
            url.substringBefore('?').substringBefore('#').lowercase().endsWith(".mpd") -> DownloadKind.DASH
            else -> DownloadKind.DIRECT
        }
        // Stream manifests and magnets are handled by their dedicated engines;
        // never send an HTTP probe to a non-HTTP URI.
        val info = if (detectedKind == DownloadKind.DIRECT && !isMagnet) {
            // The probe must send what the chunks will send: without the
            // download's own headers a cookie-gated host 403s here and the
            // add fails before any chunk runs.
            linkProber.probe(
                url,
                request.userAgent,
                headers = request.headers,
                referrer = request.referrer,
            ).getOrNull()
        } else null
        if (detectedKind == DownloadKind.DIRECT) {
            detectedKind = when (info?.mimeType?.lowercase()) {
                "application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl" -> DownloadKind.HLS
                "application/dash+xml" -> DownloadKind.DASH
                else -> DownloadKind.DIRECT
            }
        }
        val prefs = settings.current()
        if (prefs.doNotDownloadWebPages && info?.mimeType?.equals("text/html", ignoreCase = true) == true) {
            return Result.ProbeFailed("Web pages are blocked by the download settings")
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
            conflictPolicy = request.conflictPolicy ?: effectivePolicy.takeIf {
                it != ConflictPolicy.ASK
            },
        )

        return try {
            val id = repository.add(enriched)
            if (request.autoStart) serviceController.ensureServiceRunning()
            Result.Success(id)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            // The unique URL index is the race backstop: a concurrent add of
            // the same URL passed the check-then-insert above and lost here.
            Result.DuplicateActive
        } catch (e: Exception) {
            Result.ProbeFailed(e.message ?: "Could not add download")
        }
    }
}
