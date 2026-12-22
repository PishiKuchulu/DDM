package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.database.entity.DownloadChunkEntity
import com.vertex.dm.core.storage.FileIntegrityVerifier
import com.vertex.dm.core.storage.StorageManager
import com.vertex.dm.core.storage.model.DownloadTarget
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Merges finished chunk part files into the final destination stream and runs
 * integrity verification. Temp files are only removed after verification
 * succeeds so a crash mid-merge never destroys progress.
 */
class FileAssembler(
    private val storageManager: StorageManager,
) {

    data class AssemblyResult(
        val prepared: DownloadTarget.Prepared,
        val totalBytes: Long,
        val actualChecksum: String?,
    )

    /**
     * @param chunks ordered chunk rows, all marked complete.
     * @param expectedTotalBytes -1 when unknown.
     * @param expectedChecksum nullable hex digest to verify.
     * @param conflictPolicy how to react when the destination file exists.
     */
    fun assemble(
        target: DownloadTarget,
        chunks: List<DownloadChunkEntity>,
        expectedTotalBytes: Long,
        checksumAlgorithm: String?,
        expectedChecksum: String?,
        conflictPolicy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    ): AssemblyResult {
        val prepared = storageManager.prepareTarget(target, conflictPolicy)
        try {
            return assembleInto(prepared, chunks, expectedTotalBytes, checksumAlgorithm, expectedChecksum)
        } catch (t: Throwable) {
            // Never leave a truncated/corrupt file behind: remove the partial
            // target so a retry starts clean and users never open garbage.
            runCatching { storageManager.delete(prepared) }
            throw t
        }
    }

    private fun assembleInto(
        prepared: DownloadTarget.Prepared,
        chunks: List<DownloadChunkEntity>,
        expectedTotalBytes: Long,
        checksumAlgorithm: String?,
        expectedChecksum: String?,
    ): AssemblyResult {
        val digest = checksumAlgorithm?.let { java.security.MessageDigest.getInstance(it) }
        var total = 0L

        val isLocalFile = prepared.target is DownloadTarget.AppPrivate
        val localFinalFile = if (isLocalFile) android.net.Uri.parse(prepared.uri).path?.let(::File) else null
        val stagingFile = localFinalFile?.let { File(it.parentFile, ".${it.name}.assembling") }

        val rawStream = stagingFile?.outputStream() ?: storageManager.openOutput(prepared)
        rawStream.use { rawOut ->
            val out = CountingOutputStream(rawOut, digest)
            for (chunk in chunks.sortedBy { it.chunkIndex }) {
                val file = File(chunk.tempFilePath)
                if (!file.exists()) {
                    throw IOException("Missing part file ${chunk.tempFilePath}")
                }
                file.inputStream().use { input ->
                    val buffer = ByteArray(128 * 1024)
                    var toRead = chunk.downloadedBytes
                    while (toRead > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), toRead).toInt())
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        total += read
                        toRead -= read
                    }
                }
            }
            out.flush()
        }

        if (expectedTotalBytes > 0 && total != expectedTotalBytes) {
            stagingFile?.delete()
            throw com.vertex.dm.core.common.errors.VertexError.FileSizeMismatch(
                expected = expectedTotalBytes,
                actual = total,
            )
        }

        var actualChecksum: String? = null
        if (checksumAlgorithm != null && expectedChecksum != null) {
            val computed = digest?.digest()?.joinToString("") { "%02x".format(it) }
            actualChecksum = computed
            if (!FileIntegrityVerifier.matches(expectedChecksum, computed)) {
                stagingFile?.delete()
                throw com.vertex.dm.core.common.errors.VertexError.ChecksumMismatch(checksumAlgorithm)
            }
        }

        // Atomic move into final app-private destination once verified (CORE-15).
        if (stagingFile != null && localFinalFile != null) {
            if (localFinalFile.exists()) localFinalFile.delete()
            if (!stagingFile.renameTo(localFinalFile)) {
                stagingFile.copyTo(localFinalFile, overwrite = true)
                stagingFile.delete()
            }
        }

        storageManager.finalizeMediaStore(prepared)
        return AssemblyResult(prepared, total, actualChecksum)
    }

    /** Deletes part files — only called after successful verification. */
    fun cleanupChunks(chunks: List<DownloadChunkEntity>) {
        chunks.forEach { runCatching { File(it.tempFilePath).delete() } }
        chunks.firstOrNull()?.tempFilePath?.let { path ->
            File(path).parentFile?.takeIf { it.isDirectory }?.delete()
        }
    }

    /** Streaming digest of an already-assembled target (manual re-verify). */
    fun verify(prepared: DownloadTarget.Prepared, algorithm: String): String? =
        storageManager.openInput(prepared).use { FileIntegrityVerifier.digest(algorithm, it) }

    private class CountingOutputStream(
        private val delegate: OutputStream,
        private val digest: java.security.MessageDigest?,
    ) : OutputStream() {
        override fun write(b: Int) {
            delegate.write(b)
            digest?.update(b.toByte())
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            digest?.update(b, off, len)
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}
