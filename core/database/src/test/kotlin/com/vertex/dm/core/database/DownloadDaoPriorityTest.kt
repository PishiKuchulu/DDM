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

/**
 * Priority is stored as a TEXT name (HIGH/NORMAL/LOW), so alphabetical
 * ordering would rank NORMAL above HIGH. getQueue() must rank by
 * priority value first, then queue_order.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadDaoPriorityTest {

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
    fun `getQueue returns HIGH before NORMAL before LOW`() = runBlocking {
        insert(priority = "NORMAL", queueOrder = 0)
        insert(priority = "LOW", queueOrder = 0)
        insert(priority = "HIGH", queueOrder = 99)

        val queue = db.downloadDao().getQueue()

        assertEquals(listOf("HIGH", "NORMAL", "LOW"), queue.map { it.priority })
    }

    @Test
    fun `getQueue orders equal priority by queue_order`() = runBlocking {
        insert(priority = "HIGH", queueOrder = 5)
        insert(priority = "HIGH", queueOrder = 1)

        val queue = db.downloadDao().getQueue()

        assertEquals(listOf(1L, 5L), queue.map { it.queueOrder })
    }

    private suspend fun insert(priority: String, queueOrder: Long) {
        db.downloadDao().insert(
            DownloadEntity(
                url = "https://example.com/$priority-$queueOrder",
                finalFileName = "file.bin",
                displayName = "file.bin",
                mimeType = "application/octet-stream",
                category = "OTHER",
                status = "QUEUED",
                priority = priority,
                saveLocationUri = null,
                finalFileUri = null,
                totalBytes = 100,
                downloadedBytes = 0,
                createdAt = queueOrder,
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
                supportsResume = true,
                serverSupportsRange = true,
                eTag = null,
                lastModified = null,
                autoResumeEnabled = true,
                isHidden = false,
                isDeleted = false,
                queueOrder = queueOrder,
                errorLog = null,
            ),
        )
    }
}
