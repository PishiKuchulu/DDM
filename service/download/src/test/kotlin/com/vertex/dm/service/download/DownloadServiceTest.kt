package com.vertex.dm.service.download

import android.content.Intent
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.database.dao.DownloadDao
import com.vertex.dm.core.database.entity.DownloadEntity
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.downloader.engine.DownloadEngine
import com.vertex.dm.core.downloader.model.DownloadProgress
import com.vertex.dm.core.torrent.engine.TorrentSessionManager
import com.vertex.dm.service.download.notifications.DownloadNotifications
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import com.vertex.dm.core.data.di.DataModule
import com.vertex.dm.core.database.di.DatabaseModule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

/**
 * AUD-508/RT-06 (service level): a throwing download action surfaces as
 * a per-download failure notification and the service survives, and the
 * long-lived Room observer restarts after a failure instead of dying
 * silently (it retries after a 5 s delay).
 *
 * The service is an @AndroidEntryPoint, so its Hilt inject() runs in
 * onCreate(): the test must run under HiltTestApplication with the
 * collaborators supplied as @BindValue mocks, or inject() throws
 * "Hilt service must be attached to an @HiltAndroidApp Application".
 */
@HiltAndroidTest
@UninstallModules(DatabaseModule::class, DataModule::class)
@RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34])
class DownloadServiceTest {

    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @BindValue
    @JvmField
    val engine: DownloadEngine = mockk(relaxed = true)

    @BindValue
    @JvmField
    val notifications: DownloadNotifications = mockk(relaxed = true)

    @BindValue
    @JvmField
    val downloadDao: DownloadDao = mockk(relaxed = true)

    @BindValue
    @JvmField
    val settingsRepository: SettingsRepository = mockk(relaxed = true)

    // BootReceiver (the module's other @AndroidEntryPoint, also an entry
    // point of the Hilt test component) injects DownloadRepository, and
    // RestoreStateUseCase needs it too — DataModule is uninstalled, so
    // the binding must come from here or Dagger reports MissingBinding.
    @BindValue
    @JvmField
    val downloadRepository: DownloadRepository = mockk(relaxed = true)

    @BindValue
    @JvmField
    val torrentSessionManager: TorrentSessionManager = mockk(relaxed = true)

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun startService(): DownloadService {
        every { engine.progress } returns MutableStateFlow(emptyMap<Long, DownloadProgress>())
        every { settingsRepository.preferences } returns MutableStateFlow(UserPreferences())
        val controller = Robolectric.buildService(DownloadService::class.java)
        controller.create()
        return controller.get()
    }

    private fun pauseIntent(id: Long) =
        Intent(DownloadServiceCommands.ACTION_PAUSE).apply {
            putExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, id)
        }

    private fun completedEntity(id: Long) = DownloadEntity(
        url = "https://example.com/done.bin",
        finalFileName = "done.bin",
        displayName = "done.bin",
        mimeType = "application/octet-stream",
        category = "OTHER",
        status = "COMPLETED",
        priority = "NORMAL",
        saveLocationUri = null,
        finalFileUri = null,
        totalBytes = 100,
        downloadedBytes = 100,
        createdAt = 1_700_000_000,
        startedAt = null,
        completedAt = 1_700_000_100,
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
    ).copy(id = id)

    @After
    fun tearDown() {
        // The service's Default-dispatcher scope keeps running after the
        // test; Robolectric tears the sandbox down per test, so nothing
        // else is needed here.
    }

    @Test fun `pause action delegates to the engine`() {
        val service = startService()
        service.onStartCommand(pauseIntent(7L), 0, 1)
        coVerify(timeout = 5_000) { engine.pause(7L) }
    }

    @Test fun `throwing pause posts a failure notification and the service survives`() {
        coEvery { engine.pause(any()) } throws RuntimeException("engine boom")
        val service = startService()
        service.onStartCommand(pauseIntent(7L), 0, 1)
        coVerify(timeout = 5_000) {
            notifications.postImportant(any(), any())
        }
        // The service is still alive: a second action is still dispatched.
        coEvery { engine.resume(any()) } returns Unit
        service.onStartCommand(
            Intent(DownloadServiceCommands.ACTION_RESUME).apply {
                putExtra(DownloadServiceCommands.EXTRA_DOWNLOAD_ID, 7L)
            },
            0, 2,
        )
        coVerify(timeout = 5_000) { engine.resume(7L) }
    }

    @Test fun `outcome observer restarts after a failure and still notifies`() = runBlocking {
        val collects = AtomicInteger(0)
        val rows = MutableStateFlow<List<DownloadEntity>>(emptyList())
        every { downloadDao.observeAll() } answers {
            flow {
                if (collects.incrementAndGet() == 1) throw RuntimeException("db boom")
                emitAll(rows)
            }
        }
        startService()
        // The observer retries after its 5 s delay; give it time to resubscribe.
        delay(6_500)
        assert(collects.get() >= 2) { "observer never retried, collects=${collects.get()}" }
        // Now a completion transition must still produce a notification.
        rows.value = listOf(completedEntity(9L).copy(status = "QUEUED"))
        delay(300)
        rows.value = listOf(completedEntity(9L))
        coVerify(timeout = 5_000) {
            notifications.postImportant(any(), any())
        }
    }
}
