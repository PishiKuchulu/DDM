package com.vertex.dm.core.storage

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.storage.model.DownloadTarget
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorageManagerSecurityTest {

    private lateinit var storageManager: StorageManager
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        storageManager = StorageManager(ApplicationProvider.getApplicationContext<Application>())
        tempDir = Files.createTempDirectory("vertex-storage-sec").toFile()
    }

    @Test
    fun `exportDirectory rejects path traversal root names`() {
        val source = File(tempDir, "src-torrent").apply {
            mkdirs()
            File(this, "payload.bin").writeText("ok")
        }
        listOf("../evil", "..", ".", "nested/evil", "nested\\evil", "foo..bar", "").forEach { badName ->
            val result = runCatching {
                storageManager.exportDirectory(source, null, badName, ConflictPolicy.AUTO_RENAME)
            }
            assertThat(result.isFailure).isTrue()
            assertThat(result.exceptionOrNull()).isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `delete removes auto-renamed target without touching pre-existing original file`() {
        val original = File(tempDir, "file.zip").apply { writeText("keep-me") }
        val target = DownloadTarget.AppPrivate(directory = tempDir, fileName = "file.zip")

        val prepared = storageManager.prepareTarget(target, ConflictPolicy.AUTO_RENAME)
        assertThat(prepared.displayName).isEqualTo("file (1).zip")
        val renamedFile = File(tempDir, prepared.displayName)
        assertThat(renamedFile.exists()).isTrue()

        val deleted = storageManager.delete(prepared)
        assertThat(deleted).isTrue()
        assertThat(renamedFile.exists()).isFalse()
        assertThat(original.exists()).isTrue()
        assertThat(original.readText()).isEqualTo("keep-me")
    }
}
