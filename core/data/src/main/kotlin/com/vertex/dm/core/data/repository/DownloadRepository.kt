package com.vertex.dm.core.data.repository

import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.model.Download
import com.vertex.dm.core.common.DownloadPriority
import kotlinx.coroutines.flow.Flow

/**
 * Facade over DB + engine used by ViewModels through use cases.
 */
interface DownloadRepository {

    /** All non-deleted downloads merged with live engine progress. */
    fun observeDownloads(): Flow<List<Download>>

    fun observeDownload(id: Long): Flow<Download?>

    fun observeRecentCompleted(limit: Int = 10): Flow<List<Download>>

    fun observeFailed(): Flow<List<Download>>

    suspend fun add(request: AddDownloadRequest): Long

    /** Inserts many downloads in a single DB transaction without engine stampede (QUEUE-05). */
    suspend fun addBulk(requests: List<AddDownloadRequest>): List<Long>

    suspend fun pause(id: Long)

    suspend fun resume(id: Long)

    suspend fun forceStart(id: Long)

    suspend fun cancel(id: Long)

    suspend fun restart(id: Long)

    suspend fun retry(id: Long)

    suspend fun updateUrl(id: Long, newUrl: String)

    suspend fun updateSpeedLimit(id: Long, limitBps: Long)

    suspend fun updateSaveLocation(id: Long, treeUri: String?)

    suspend fun setTorrentFilePriorities(downloadId: Long, priorities: Map<Int, Int>)

    suspend fun setTorrentSequential(downloadId: Long, enabled: Boolean)

    fun forceRecheckTorrent(downloadId: Long)

    fun forceReannounceTorrent(downloadId: Long)

    fun addTorrentTracker(downloadId: Long, trackerUrl: String): Boolean

    fun getTorrentDetails(downloadId: Long): com.vertex.dm.core.torrent.engine.TorrentEngine.DetailsSnapshot?

    suspend fun pauseAll()

    suspend fun resumeAll()

    suspend fun retryAllFailed()

    /** Removes the row; optionally deletes the finished file too. */
    suspend fun remove(id: Long, deleteFile: Boolean)

    suspend fun setPriority(id: Long, priority: DownloadPriority)

    /** Moves a queued download up/down within its priority band. */
    suspend fun moveInQueue(id: Long, up: Boolean)

    suspend fun findActiveByUrl(url: String): Download?

    suspend fun findAnyByUrl(url: String): Download?

    /** Outcome of checksum verification: computed digest + whether it matched. */
    data class ChecksumOutcome(val matches: Boolean, val actual: String)

    /** Recomputes and stores the checksum of a completed file. */
    suspend fun verifyChecksum(id: Long, algorithm: String, expected: String): ChecksumOutcome?

    /** After reboot/process death: mark interrupted downloads paused (or queued). */
    suspend fun restoreInterrupted()

    suspend fun clearHistory()

    suspend fun deleteCompletedFile(id: Long): Boolean
}
