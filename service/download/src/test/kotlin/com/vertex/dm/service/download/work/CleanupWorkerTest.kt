package com.vertex.dm.service.download.work

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationMode
import com.vertex.dm.core.common.cache.CacheLocationResolver
import com.vertex.dm.core.common.cache.CacheLocationSetting
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.database.entity.TorrentMetadataEntity
import com.vertex.dm.core.datastore.UserPreferences
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * AUD-580/RT-06 (worker level): the daily cleanup sweep deletes orphan
 * temp/torrent dirs but never a dir that belongs to an actively seeding
 * torrent, and a failing step surfaces as retry (failure on attempt 3+)
 * instead of silent success.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleanupWorkerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: VertexDatabase
    private var settings: SettingsRepository = mockk()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, VertexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        coEvery { settings.current() } returns UserPreferences()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun worker(runAttemptCount: Int = 1): CleanupWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = CleanupWorker(
                appContext = appContext,
                params = workerParameters,
                chunkDao = db.downloadChunkDao(),
                historyDao = db.downloadHistoryDao(),
                downloadDao = db.downloadDao(),
                torrentMetadataDao = db.torrentMetadataDao(),
                settings = settings,
                partStore = mockk(relaxed = true),
            )
        }
        return TestListenableWorkerBuilder<CleanupWorker>(context)
            .setWorkerFactory(factory)
            .setRunAttemptCount(runAttemptCount)
            .build()
    }

    private fun partsRoot(): File = CacheLocationResolver.allPartsRoots(
        context, CacheLocationSetting(CacheLocationMode.INTERNAL, null),
    ).first()

    private fun torrentRoot(): File = CacheLocationResolver.allTorrentRoots(
        context, CacheLocationSetting(CacheLocationMode.INTERNAL, null),
    ).first()

    private fun entity(url: String, status: String) = DownloadEntity(
        url = url,
        finalFileName = "file.bin",
        displayName = "file.bin",
        mimeType = "application/octet-stream",
        category = "OTHER",
        status = status,
        priority = "NORMAL",
        saveLocationUri = null,
        finalFileUri = null,
        totalBytes = 100,
        downloadedBytes = 0,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = null,
        lastError = null,
        retryCount = 0,
        maxRetries = 3,
        connectionCount = 1,
        speedLimitBytesPerSec = 0,
        headersJson = null,
        userAgent = null,
        referrer = null,
        networkPolicy = "ANY",
        requiresCharging = false,
        requiresUnmeteredNetwork = false,
        checksumAlgorithm = null,
        expectedChecksum = null,
        actualChecksum = null,
        supportsResume = false,
        serverSupportsRange = false,
        eTag = null,
        lastModified = null,
        autoResumeEnabled = true,
        isHidden = false,
        isDeleted = false,
        queueOrder = 5,
        errorLog = null,
    )

    private fun torrentRow(id: Long, seedEnabled: Boolean) = TorrentMetadataEntity(
        downloadId = id,
        infoHashV1 = "aabbcc",
        infoHashV2 = null,
        metadataState = "READY",
        torrentName = "t.bin",
        totalSizeBytes = 100,
        fileCount = 1,
        pieceLengthBytes = 16384,
        pieceCount = 1,
        isPrivate = false,
        trackersJson = "[]",
        sourceUri = null,
        seedEnabled = seedEnabled,
    )

    @Test fun `orphan temp dir with no row is deleted`() = runBlocking {
        val orphan = File(partsRoot(), "999").apply { mkdirs() }
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(orphan.exists()).isFalse()
    }

    @Test fun `orphan torrent dir with no row is deleted`() = runBlocking {
        // AUD-579: a torrent-root dir whose download id has no DB row at
        // all (not just a completed non-seeding row) is swept as well.
        val orphan = File(torrentRoot(), "999").apply { mkdirs() }
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(orphan.exists()).isFalse()
    }

    @Test fun `temp dir of a download with chunk rows is kept`() = runBlocking {
        val id = db.downloadDao().insert(entity("https://example.com/a.bin", "QUEUED"))
        db.downloadChunkDao().insertAll(
            listOf(
                DownloadChunkEntity(
                    downloadId = id, chunkIndex = 0, startByte = 0, endByte = 99,
                    downloadedBytes = 0, status = "PENDING",
                    tempFilePath = "/tmp/x.part", eTag = null,
                    lastUpdated = System.currentTimeMillis(),
                ),
            ),
        )
        val dir = File(partsRoot(), id.toString()).apply { mkdirs() }
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(dir.exists()).isTrue()
    }

    @Test fun `completed seeding torrent dir is kept`() = runBlocking {
        val id = db.downloadDao().insert(entity("https://example.com/t.bin", "COMPLETED"))
        db.torrentMetadataDao().upsert(torrentRow(id, seedEnabled = true))
        val dir = File(torrentRoot(), id.toString()).apply { mkdirs() }
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(dir.exists()).isTrue()
    }

    @Test fun `completed non-seeding torrent dir is deleted`() = runBlocking {
        val id = db.downloadDao().insert(entity("https://example.com/t2.bin", "COMPLETED"))
        db.torrentMetadataDao().upsert(torrentRow(id, seedEnabled = false))
        val dir = File(torrentRoot(), id.toString()).apply { mkdirs() }
        assertThat(worker().doWork()).isEqualTo(ListenableWorker.Result.success())
        assertThat(dir.exists()).isFalse()
    }

    @Test fun `throwing step returns retry on the first attempt`() = runBlocking {
        coEvery { settings.current() } throws RuntimeException("prefs boom")
        assertThat(worker(runAttemptCount = 1).doWork())
            .isEqualTo(ListenableWorker.Result.retry())
    }

    @Test fun `throwing step returns failure on attempt three`() = runBlocking {
        coEvery { settings.current() } throws RuntimeException("prefs boom")
        assertThat(worker(runAttemptCount = 3).doWork())
            .isEqualTo(ListenableWorker.Result.failure())
    }
}
