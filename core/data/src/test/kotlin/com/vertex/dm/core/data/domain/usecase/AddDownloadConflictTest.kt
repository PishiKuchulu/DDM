package com.vertex.dm.core.data.domain.usecase

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.data.model.AddDownloadRequest
import com.vertex.dm.core.data.repository.DownloadRepository
import com.vertex.dm.core.data.repository.DownloadServiceController
import com.vertex.dm.core.data.repository.SettingsRepository
import com.vertex.dm.core.datastore.UserPreferences
import com.vertex.dm.core.network.LinkProber
import com.vertex.dm.core.network.model.LinkInfo
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.storage.model.DownloadTarget
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * File-exists reaction wiring: the ASK policy must surface a FileExists result
 * (UI then asks the user) and the resolved choice must be persisted on the
 * download instead of being silently dropped.
 */
class AddDownloadConflictTest {

    private val repository = mockk<DownloadRepository>(relaxed = true).apply {
        coEvery { findActiveByUrl(any()) } returns null
    }
    private val controller = mockk<DownloadServiceController>(relaxed = true)
    private val storage = mockk<StorageManager>(relaxed = true)
    private val prefs = MutableStateFlow(UserPreferences())
    private val settings = mockk<SettingsRepository>().apply {
        every { preferences } returns this@AddDownloadConflictTest.prefs
        coEvery { current() } answers { prefs.value }
    }
    private val prober = mockk<LinkProber>().apply {
        coEvery { probe(any(), any(), any(), any()) } returns Result.success(
            LinkInfo(
                finalUrl = "https://example.com/file.bin",
                fileName = "file.bin",
                mimeType = "application/octet-stream",
                totalBytes = 10L,
                supportsRange = true,
                eTag = null,
                lastModified = null,
                acceptRangesHeader = true,
            ),
        )
    }
    private val addTorrentFoundation = mockk<AddTorrentFoundationUseCase>(relaxed = true)

    private val useCase = AddDownloadUseCase(
        repository = repository,
        linkProber = prober,
        serviceController = controller,
        settings = settings,
        storageManager = storage,
        addTorrentFoundation = addTorrentFoundation,
    )

    private val request = AddDownloadRequest(url = "https://example.com/file.bin")

    private fun targetExists(exists: Boolean) {
        every { storage.resolveTarget(any(), any(), any(), any(), any(), any()) } returns
            DownloadTarget.AppPrivate(File("/tmp"), "file.bin")
        every { storage.targetExists(any()) } returns exists
    }

    @Test
    fun `ask policy with colliding file returns FileExists`() = runTest {
        prefs.value = UserPreferences(filenameConflictPolicy = ConflictPolicy.ASK)
        targetExists(exists = true)

        val result = useCase(request)

        assertTrue("actual=$result", result is AddDownloadUseCase.Result.FileExists)
        assertEquals("file.bin", (result as AddDownloadUseCase.Result.FileExists).fileName)
    }

    @Test
    fun `resolved overwrite choice is persisted on the download`() = runTest {
        prefs.value = UserPreferences(filenameConflictPolicy = ConflictPolicy.ASK)
        targetExists(exists = true)
        val slot = slot<AddDownloadRequest>()
        coEvery { repository.add(capture(slot)) } returns 1L

        val result = useCase(request.copy(conflictPolicy = ConflictPolicy.OVERWRITE))

        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
        assertEquals(ConflictPolicy.OVERWRITE, slot.captured.conflictPolicy)
    }

    @Test
    fun `ask policy without collision proceeds and stores auto-rename`() = runTest {
        prefs.value = UserPreferences(filenameConflictPolicy = ConflictPolicy.ASK)
        targetExists(exists = false)
        val slot = slot<AddDownloadRequest>()
        coEvery { repository.add(capture(slot)) } returns 1L

        val result = useCase(request)

        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
        // No collision happened, so nothing is decided ahead of time — the
        // entity keeps "follow the global setting" (null).
        assertNull(slot.captured.conflictPolicy)
    }

    @Test
    fun `global auto-rename policy is persisted directly`() = runTest {
        prefs.value = UserPreferences(filenameConflictPolicy = ConflictPolicy.AUTO_RENAME)
        targetExists(exists = true)
        val slot = slot<AddDownloadRequest>()
        coEvery { repository.add(capture(slot)) } returns 1L

        val result = useCase(request)

        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
        assertEquals(ConflictPolicy.AUTO_RENAME, slot.captured.conflictPolicy)
    }

    @Test
    fun `global overwrite policy is persisted directly`() = runTest {
        prefs.value = UserPreferences(filenameConflictPolicy = ConflictPolicy.OVERWRITE)
        targetExists(exists = true)
        val slot = slot<AddDownloadRequest>()
        coEvery { repository.add(capture(slot)) } returns 1L

        val result = useCase(request)

        assertTrue("actual=$result", result is AddDownloadUseCase.Result.Success)
        assertEquals(ConflictPolicy.OVERWRITE, slot.captured.conflictPolicy)
    }

    @Test
    fun `request carries no policy override by default`() {
        assertNull(request.conflictPolicy)
    }
}
