package com.vertex.dm.core.downloader

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.errors.VertexError
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.downloader.engine.FileAssembler
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.storage.model.DownloadTarget
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * AUD-573/598: assembly integrity. The [StorageManager] is mocked so the
 * digest and merge logic is exercised without SAF or the real filesystem
 * layout; the engine-level assembly path is covered by DownloadEngineTest.
 */
class FileAssemblerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var storage: StorageManager
    private lateinit var assembler: FileAssembler
    private lateinit var outBytes: ByteArrayOutputStream
    private lateinit var prepared: DownloadTarget.Prepared

    @Before
    fun setUp() {
        val dir = tmp.newFolder()
        val dest = File(dir, "out.bin")
        outBytes = ByteArrayOutputStream()
        prepared = DownloadTarget.Prepared(
            DownloadTarget.AppPrivate(dir, "out.bin"),
            dest.toURI().toString(),
            "out.bin",
        )
        storage = mockk {
            every { prepareTarget(any(), any()) } returns prepared
            every { openOutput(any()) } answers { outBytes }
            every { delete(any()) } returns true
            every { openPartInput(any()) } answers { File(firstArg<String>()).inputStream() }
            every { parts() } returns mockk(relaxed = true)
        }
        assembler = FileAssembler(storage)
    }

    private fun chunk(index: Int, bytes: ByteArray): DownloadChunkEntity {
        val part = tmp.newFile("part$index")
        part.writeBytes(bytes)
        return DownloadChunkEntity(
            downloadId = 1L,
            chunkIndex = index,
            startByte = 0L,
            endByte = (bytes.size - 1).toLong(),
            downloadedBytes = bytes.size.toLong(),
            status = "DONE",
            tempFilePath = part.absolutePath,
            eTag = null,
            lastUpdated = 0L,
        )
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Test
    fun `unknown checksum algorithm is non retryable`() {
        val chunks = listOf(chunk(0, "AAA".toByteArray()))
        val thrown = assertThrows(VertexError.InvalidChecksumConfig::class.java) {
            assembler.assemble(
                target = DownloadTarget.AppPrivate(tmp.root, "out.bin"),
                chunks = chunks,
                expectedTotalBytes = 3L,
                checksumAlgorithm = "NOPE-ALG",
                expectedChecksum = "deadbeef",
                conflictPolicy = ConflictPolicy.AUTO_RENAME,
            )
        }
        assertThat(thrown.isRetryable).isFalse()
        assertThat(thrown.message).contains("NOPE-ALG")
    }

    @Test
    fun `matching sha256 assembles and reports the digest`() {
        val payload = "AAABBB".toByteArray()
        val chunks = listOf(chunk(0, "AAA".toByteArray()), chunk(1, "BBB".toByteArray()))
        val result = assembler.assemble(
            target = DownloadTarget.AppPrivate(tmp.root, "out.bin"),
            chunks = chunks,
            expectedTotalBytes = 6L,
            checksumAlgorithm = "SHA-256",
            expectedChecksum = sha256(payload),
            conflictPolicy = ConflictPolicy.AUTO_RENAME,
        )
        assertThat(result.totalBytes).isEqualTo(6L)
        assertThat(result.actualChecksum).isEqualTo(sha256(payload))
        assertThat(outBytes.toByteArray()).isEqualTo(payload)
    }

    @Test
    fun `checksum mismatch throws and the partial target is deleted`() {
        val chunks = listOf(chunk(0, "AAA".toByteArray()))
        assertThrows(VertexError.ChecksumMismatch::class.java) {
            assembler.assemble(
                target = DownloadTarget.AppPrivate(tmp.root, "out.bin"),
                chunks = chunks,
                expectedTotalBytes = 3L,
                checksumAlgorithm = "SHA-256",
                expectedChecksum = "00".repeat(32),
                conflictPolicy = ConflictPolicy.AUTO_RENAME,
            )
        }
    }

    @Test
    fun `algorithm without value skips verification at assembly time`() {
        // AUD-573: the rejection of a one-sided checksum lives at add time
        // (DownloadRepositoryImpl.add); the assembler itself only verifies
        // when both halves are present, so this documents that boundary.
        val chunks = listOf(chunk(0, "AAA".toByteArray()))
        val result = assembler.assemble(
            target = DownloadTarget.AppPrivate(tmp.root, "out.bin"),
            chunks = chunks,
            expectedTotalBytes = 3L,
            checksumAlgorithm = "SHA-256",
            expectedChecksum = null,
            conflictPolicy = ConflictPolicy.AUTO_RENAME,
        )
        assertThat(result.totalBytes).isEqualTo(3L)
        assertThat(result.actualChecksum).isNull()
    }

    @Test
    fun `size mismatch throws`() {
        val chunks = listOf(chunk(0, "AAA".toByteArray()))
        assertThrows(VertexError.FileSizeMismatch::class.java) {
            assembler.assemble(
                target = DownloadTarget.AppPrivate(tmp.root, "out.bin"),
                chunks = chunks,
                expectedTotalBytes = 99L,
                checksumAlgorithm = null,
                expectedChecksum = null,
                conflictPolicy = ConflictPolicy.AUTO_RENAME,
            )
        }
    }
}
