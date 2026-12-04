package com.vertex.dm.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.vertex.dm.core.database.entity.DownloadEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** updateSpeedLimit() must persist the per-download cap for later runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadDaoSpeedLimitTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private lateinit var db: VertexDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, VertexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `updateSpeedLimit persists the new cap`() = runBlocking {
        val id = insert(speedLimitBytesPerSec = 0)

        db.downloadDao().updateSpeedLimit(id, 204_800)

        assertEquals(204_800L, db.downloadDao().getById(id)?.speedLimitBytesPerSec)
    }

    @Test
    fun `updateSpeedLimit back to zero restores unlimited`() = runBlocking {
        val id = insert(speedLimitBytesPerSec = 102_400)

        db.downloadDao().updateSpeedLimit(id, 0)

        assertEquals(0L, db.downloadDao().getById(id)?.speedLimitBytesPerSec)
    }

    private suspend fun insert(speedLimitBytesPerSec: Long): Long {
        return db.downloadDao().insert(
            DownloadEntity(
                url = "https://example.com/limit-$speedLimitBytesPerSec",
                finalFileName = "file.bin",
                displayName = "file.bin",
                mimeType = "application/octet-stream",
                category = "OTHER",
                status = "QUEUED",
                priority = "NORMAL",
                saveLocationUri = null,
                finalFileUri = null,
                totalBytes = 100,
                downloadedBytes = 0,
                createdAt = 1,
                startedAt = null,
                completedAt = null,
                lastError = null,
                retryCount = 0,
                maxRetries = 3,
                connectionCount = 1,
                speedLimitBytesPerSec = speedLimitBytesPerSec,
                headersJson = null,
                userAgent = null,
                referrer = null,
                networkPolicy = "ANY",
                requiresCharging = false,
                requiresUnmeteredNetwork = false,
                checksumAlgorithm = null,
                expectedChecksum = null,
                actualChecksum = null,
                supportsResume = true,
                serverSupportsRange = true,
                eTag = null,
                lastModified = null,
                autoResumeEnabled = true,
                isHidden = false,
                isDeleted = false,
                queueOrder = 0,
                errorLog = null,
            ),
        )
    }
}
