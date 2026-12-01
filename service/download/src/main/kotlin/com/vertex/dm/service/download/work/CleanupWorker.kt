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
    private val settings: SettingsRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        runCatching { cleanupOrphanTempFiles() }
        runCatching { pruneHistoryRetention() }
        runCatching { removeDeletedFileEntries() }
        return Result.success()
    }

    private suspend fun cleanupOrphanTempFiles() {
        val referenced = chunkDao.downloadIdsWithChunks().toSet()
        val partsRoot = File(applicationContext.cacheDir, "parts")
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
