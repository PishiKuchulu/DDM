package com.vertex.dm.service.download.work

import android.content.Context
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.storage.PartStore
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Daily housekeeping:
 * 1. Removes orphan .part temp files whose download rows no longer exist
 *    (e.g., after cancelled downloads that crashed mid-cleanup).
 * 2. Prunes download history older than the configured retention window
 *    (0 = keep forever).
 * 3. When "remove deleted files from list" is on, drops history entries whose
 *    destination file no longer exists. SAF documents are probed via a
 *    ContentResolver existence check; failures never delete (safe default).
 */
@HiltWorker
class CleanupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val chunkDao: DownloadChunkDao,
    private val historyDao: DownloadHistoryDao,
    private val downloadDao: DownloadDao,
    private val torrentMetadataDao: TorrentMetadataDao,
    private val settings: SettingsRepository,
    private val partStore: PartStore,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // A step that keeps failing must surface as retry, not silent
        // success: a worker that always succeeds hides a broken sweep.
        val failures = mutableListOf<String>()
        runCatching { cleanupOrphanTempFiles() }.onFailure { failures += "temp: ${it.message}" }
        runCatching { cleanupOrphanTorrentDirs() }.onFailure { failures += "torrent: ${it.message}" }
        runCatching { pruneHistoryRetention() }.onFailure { failures += "history: ${it.message}" }
        runCatching { removeDeletedFileEntries() }.onFailure { failures += "deleted-files: ${it.message}" }
        return if (failures.isEmpty()) {
            Result.success()
        } else {
            android.util.Log.w("CleanupWorker", "Cleanup failed: ${failures.joinToString("; ")}")
            if (runAttemptCount >= 3) Result.failure() else Result.retry()
        }
    }

    private suspend fun cleanupOrphanTempFiles() {
        val referenced = chunkDao.downloadIdsWithChunks().toSet()
        val prefs = runCatching { settings.current() }.getOrNull()
        val setting = com.vertex.dm.core.common.cache.CacheLocationSetting(
            prefs?.cacheLocationMode
                ?: com.vertex.dm.core.common.cache.CacheLocationMode.INTERNAL,
            prefs?.cacheLocationCustomPath,
            prefs?.cacheLocationCustomFolderUri,
        )
        val partsRoots = com.vertex.dm.core.common.cache.CacheLocationResolver
            .allPartsRoots(applicationContext, setting)
        partsRoots.forEach { partsRoot ->
            cleanupOrphanTempFilesUnder(partsRoot, referenced)
        }
        cleanupOrphanSafEntries(referenced)
    }

    /**
     * Same orphan rule for the user-picked SAF folder: an entry whose chunk
     * rows are gone and whose download row is gone or terminal is deleted
     * from every store. Active downloads (including chunk-less media ones)
     * are never touched.
     */
    private suspend fun cleanupOrphanSafEntries(referenced: Set<Long>) {
        val ids = runCatching { partStore.listEntryIds() }.getOrElse { return }
        ids.forEach { id ->
            if (id in referenced) return@forEach
            val entity = downloadDao.getById(id) ?: run {
                runCatching { partStore.deleteEntry(id) }
                return@forEach
            }
            val status = runCatching {
                com.vertex.dm.core.common.DownloadStatus.valueOf(entity.status)
            }.getOrNull()
            if (status == null || status.isTerminal) {
                runCatching { partStore.deleteEntry(id) }
            }
        }
    }

    private suspend fun cleanupOrphanTempFilesUnder(partsRoot: File, referenced: Set<Long>) {
        if (!partsRoot.exists()) return
        partsRoot.listFiles()?.forEach { dir ->
            val id = dir.name.toLongOrNull() ?: return@forEach
            if (id in referenced) return@forEach
            // Chunk-less temp dirs still belong to media downloads, which
            // keep no chunk rows. Only delete when the row is gone or its
            // download already reached a terminal state.
            val entity = downloadDao.getById(id) ?: run {
                dir.deleteRecursively()
                return@forEach
            }
            val status = runCatching {
                com.vertex.dm.core.common.DownloadStatus.valueOf(entity.status)
            }.getOrNull()
            if (status == null || status.isTerminal) {
                dir.deleteRecursively()
            }
        }
    }

    /**
     * Torrent working dirs mirror the parts pass: a per-download dir whose
     * row is gone, or whose download reached a terminal state without
     * seeding, is orphaned. Actively seeding torrents are never deleted.
     */
    private suspend fun cleanupOrphanTorrentDirs() {
        val prefs = runCatching { settings.current() }.getOrNull()
        val setting = com.vertex.dm.core.common.cache.CacheLocationSetting(
            prefs?.cacheLocationMode
                ?: com.vertex.dm.core.common.cache.CacheLocationMode.INTERNAL,
            prefs?.cacheLocationCustomPath,
            prefs?.cacheLocationCustomFolderUri,
        )
        val torrentRoots = com.vertex.dm.core.common.cache.CacheLocationResolver
            .allTorrentRoots(applicationContext, setting)
        torrentRoots.forEach { root ->
            if (!root.exists()) return@forEach
            root.listFiles()?.forEach { dir ->
                val id = dir.name.toLongOrNull() ?: return@forEach
                if (!dir.isDirectory) return@forEach
                val entity = downloadDao.getById(id) ?: run {
                    dir.deleteRecursively()
                    return@forEach
                }
                val status = runCatching {
                    com.vertex.dm.core.common.DownloadStatus.valueOf(entity.status)
                }.getOrNull()
                // Seeding is tracked on the torrent row, not on the download
                // status: a COMPLETED torrent with seeding on must keep its
                // working dir, or seeding silently dies.
                val seeding = runCatching {
                    torrentMetadataDao.getByDownloadId(id)?.seedEnabled == true
                }.getOrDefault(false)
                if (!seeding && (status == null || status.isTerminal)) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    /** History retention: entries older than N days are dropped (0 = keep). */
    private suspend fun pruneHistoryRetention() {
        val days = settings.current().historyRetentionDays
        if (days <= 0) return
        val threshold = System.currentTimeMillis() - days * DAY_MS
        historyDao.deleteOlderThan(threshold)
    }

    /** Auto-remove entries whose backing file has vanished from storage. */
    private suspend fun removeDeletedFileEntries() {
        if (!settings.current().autoRemoveDeletedFiles) return
        val resolver = applicationContext.contentResolver
        val entries = historyDao.getAll()
        entries.forEach { entry ->
            val uri = runCatching { Uri.parse(entry.filePath) }.getOrNull()
            val exists = when (uri?.scheme) {
                // App-private files: cheap File probe.
                "file" -> uri.path?.let { File(it).exists() } ?: true
                // SAF/MediaStore documents: an openable stream proves existence.
                // FileNotFoundException = definitively gone; other failures
                // (permissions, transient IO) = can't tell → keep the entry.
                "content" -> try {
                    val stream = resolver.openInputStream(uri)
                    stream?.close()
                    stream != null
                } catch (_: java.io.FileNotFoundException) {
                    false
                } catch (_: Exception) {
                    true
                }
                // Unknown/missing scheme — never guess, keep the entry.
                else -> true
            }
            if (!exists) {
                historyDao.deleteForDownload(entry.downloadId)
                // Also remove the stale completed row from the main download
                // list; the physical file is already gone.
                downloadDao.markDeleted(entry.downloadId)
            }
        }
    }

    companion object {
        private const val WORK_NAME = "vertex_daily_cleanup"
        private const val DAY_MS = 24L * 60 * 60 * 1000

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
