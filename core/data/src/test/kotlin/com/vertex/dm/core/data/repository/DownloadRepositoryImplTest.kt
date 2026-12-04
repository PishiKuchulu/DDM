package com.vertex.dm.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.database.VertexDatabase
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.downloader.engine.DownloadEngine
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-573/575, RT-06/RT-08/RT-12 (repository level): Room-backed
 * DownloadRepositoryImpl — one-sided checksums are rejected at add time,
 * the partial unique URL index refuses live duplicates, and
 * restoreInterrupted() parks interrupted rows instead of leaving ghost
 * "downloading" states behind.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadRepositoryImplTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: VertexDatabase
    private lateinit var repository: DownloadRepositoryImpl

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, VertexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = DownloadRepositoryImpl(
            context = context,
            downloadDao = db.downloadDao(),
            historyDao = db.downloadHistoryDao(),
            engine = mockk(relaxed = true),
            torrentRepository = mockk(relaxed = true),
            serviceController = mockk(relaxed = true),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun request(url: String, autoStart: Boolean = false) =
        AddDownloadRequest(url = url, autoStart = autoStart)

    private fun entity(url: String, status: String, isDeleted: Boolean = false) =
        DownloadEntity(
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
            isDeleted = isDeleted,
            queueOrder = 5,
            errorLog = null,
        )

    @Test fun `one sided checksum algorithm without value is rejected at add`() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.add(request("https://example.com/a.bin").copy(checksumAlgorithm = "SHA-256"))
            }
        }
    }

    @Test fun `one sided checksum value without algorithm is rejected at add`() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                repository.add(request("https://example.com/b.bin").copy(expectedChecksum = "deadbeef"))
            }
        }
    }

    @Test fun `two sided checksum is accepted at add`() = runBlocking {
        val id = repository.add(
            request("https://example.com/c.bin")
                .copy(checksumAlgorithm = "SHA-256", expectedChecksum = "deadbeef"),
        )
        assertThat(id).isGreaterThan(0L)
    }

    @Test fun `add inserts and findActiveByUrl returns it`() = runBlocking {
        val id = repository.add(request("https://example.com/file.bin"))
        assertThat(id).isGreaterThan(0L)
        val found = repository.findActiveByUrl("https://example.com/file.bin")
        assertThat(found).isNotNull()
        assertThat(found!!.id).isEqualTo(id)
        assertThat(found.url).isEqualTo("https://example.com/file.bin")
    }

    @Test fun `live duplicate insert throws at the database`() = runBlocking {
        db.downloadDao().insert(entity("https://example.com/dup.bin", "QUEUED"))
        val thrown = runCatching {
            db.downloadDao().insert(entity("https://example.com/dup.bin", "PAUSED"))
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(android.database.sqlite.SQLiteConstraintException::class.java)
    }

    @Test fun `soft deleted url can be re-added`() = runBlocking {
        db.downloadDao().insert(entity("https://example.com/gone.bin", "COMPLETED", isDeleted = true))
        val id = repository.add(request("https://example.com/gone.bin"))
        assertThat(id).isGreaterThan(0L)
    }

    @Test fun `restoreInterrupted parks running and waiting rows only`() = runBlocking {
        val running = db.downloadDao().insert(entity("https://example.com/r.bin", "DOWNLOADING"))
        val waiting = db.downloadDao().insert(entity("https://example.com/w.bin", "WAITING_FOR_WIFI"))
        val done = db.downloadDao().insert(entity("https://example.com/d.bin", "COMPLETED"))
        repository.restoreInterrupted()
        assertThat(db.downloadDao().getById(running)?.status).isEqualTo("PAUSED")
        assertThat(db.downloadDao().getById(waiting)?.status).isEqualTo("PAUSED")
        assertThat(db.downloadDao().getById(done)?.status).isEqualTo("COMPLETED")
    }

    @Test fun `setPriority persists the new priority`() = runBlocking {
        val id = repository.add(request("https://example.com/p.bin"))
        repository.setPriority(id, com.vertex.dm.core.common.DownloadPriority.HIGH)
        assertThat(db.downloadDao().getById(id)?.priority).isEqualTo("HIGH")
    }
}
