package com.vertex.dm.core.data.repository

import android.content.Context
import android.net.Uri
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.entity.DownloadHistoryEntity
import com.vertex.dm.core.storage.StorageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A completed file shown in the Files / Library screen. */
data class CompletedFile(
    val downloadId: Long,
    val fileName: String,
    val filePath: String,
    val fileSize: Long,
    val category: DownloadCategory,
    val mimeType: String?,
    val completedAt: Long,
    val openedAt: Long?,
    val favorite: Boolean,
    val sourceUrl: String,
)

data class StorageSummary(
    val totalDownloadedBytes: Long,
    val fileCount: Int,
)

interface FileRepository {
    fun observeFiles(): Flow<List<CompletedFile>>
    fun observeStorageSummary(): Flow<StorageSummary>
    suspend fun markOpened(downloadId: Long)
    suspend fun setFavorite(downloadId: Long, favorite: Boolean)
    suspend fun deleteFile(completed: CompletedFile): Boolean
    suspend fun clearHistory()
    fun exists(file: CompletedFile): Boolean
    suspend fun totalBytes(): Long
}

@Singleton
class FileRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val historyDao: DownloadHistoryDao,
    private val downloadDao: DownloadDao,
    private val storageManager: StorageManager,
) : FileRepository {

    override fun observeFiles(): Flow<List<CompletedFile>> =
        historyDao.observeAll().map { list -> list.map { it.toModel() } }

    override fun observeStorageSummary(): Flow<StorageSummary> =
        historyDao.observeAll().map { list ->
            StorageSummary(
                totalDownloadedBytes = list.sumOf { it.fileSize },
                fileCount = list.size,
            )
        }

    override suspend fun markOpened(downloadId: Long) {
        historyDao.markOpened(downloadId, System.currentTimeMillis())
    }

    override suspend fun setFavorite(downloadId: Long, favorite: Boolean) {
        historyDao.getByDownloadId(downloadId)?.let { historyDao.setFavorite(it.id, favorite) }
    }

    override suspend fun deleteFile(completed: CompletedFile): Boolean {
        val deleted = runCatching {
            val uri = Uri.parse(completed.filePath)
            if (uri.scheme == "file") {
                // Torrent results are directories; File.delete() fails on
                // non-empty dirs, so remove the whole tree instead.
                val path = uri.path ?: return@runCatching false
                val target = File(path)
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
        if (deleted) {
            historyDao.deleteFor(listOf(completed.downloadId))
            downloadDao.markDeleted(completed.downloadId)
        }
        return deleted
    }

    override suspend fun clearHistory() {
        historyDao.clear()
    }

    override fun exists(file: CompletedFile): Boolean = runCatching {
        val uri = Uri.parse(file.filePath)
        if (uri.scheme == "file") {
            val path = uri.path ?: return@runCatching false
            File(path).exists()
        } else {
            if (context.contentResolver.getType(uri) != null) return@runCatching true
            context.contentResolver.openInputStream(uri)?.use { _ -> } != null
        }
    }.getOrDefault(false)

    override suspend fun totalBytes(): Long = historyDao.totalBytes()

    private fun DownloadHistoryEntity.toModel() = CompletedFile(
        downloadId = downloadId,
        fileName = fileName,
        filePath = filePath,
        fileSize = fileSize,
        category = DownloadCategory.fromNameOrNull(category),
        mimeType = mimeType,
        completedAt = completedAt,
        openedAt = openedAt,
        favorite = favorite,
        sourceUrl = sourceUrl,
    )
}
