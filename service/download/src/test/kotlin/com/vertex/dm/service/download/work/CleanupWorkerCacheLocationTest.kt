package com.vertex.dm.service.download.work

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkerParameters
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationMode
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadChunkDao
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.dao.DownloadHistoryDao
import com.vertex.dm.core.database.dao.TorrentMetadataDao
import com.vertex.dm.core.datastore.UserPreferences
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * The daily worker follows the user's cache location: orphan part dirs are
 * swept under the chosen root as well as the legacy internal root, while
 * dirs that still have chunk rows are kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleanupWorkerCacheLocationTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    private fun worker(mode: CacheLocationMode, referenced: List<Long>): CleanupWorker {
        val chunkDao = mockk<DownloadChunkDao> {
            coEvery { downloadIdsWithChunks() } returns referenced
        }
        val historyDao = mockk<DownloadHistoryDao> {
            coEvery { getAll() } returns emptyList()
        }
        val downloadDao = mockk<DownloadDao> {
            coEvery { getById(any()) } returns null
        }
        val torrentMetadataDao = mockk<TorrentMetadataDao> {
            coEvery { getByDownloadId(any()) } returns null
        }
        val settings = mockk<SettingsRepository> {
            coEvery { current() } returns UserPreferences(cacheLocationMode = mode)
        }
        return CleanupWorker(
            context,
            mockk<WorkerParameters>(relaxed = true),
            chunkDao,
            historyDao,
            downloadDao,
            torrentMetadataDao,
            settings,
            partStore = mockk(relaxed = true),
        )
    }

    @Test fun `external mode sweeps orphan dirs under the external and legacy roots`() = runTest {
        val externalParts = File(context.externalCacheDir, "parts")
        val legacyParts = File(context.cacheDir, "parts")
        val orphanExternal = File(externalParts, "99").apply { mkdirs() }
        val orphanLegacy = File(legacyParts, "98").apply { mkdirs() }
        val kept = File(externalParts, "7").apply { mkdirs() }

        worker(CacheLocationMode.EXTERNAL, referenced = listOf(7L)).doWork()

        assertThat(orphanExternal.exists()).isFalse()
        assertThat(orphanLegacy.exists()).isFalse()
        assertThat(kept.exists()).isTrue()
    }

    @Test fun `internal mode sweeps the legacy root`() = runTest {
        val orphan = File(context.cacheDir, "parts/55").apply { mkdirs() }
        worker(CacheLocationMode.INTERNAL, referenced = emptyList()).doWork()
        assertThat(orphan.exists()).isFalse()
    }
}
