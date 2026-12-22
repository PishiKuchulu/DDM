package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Secure ZIP extractor with path-traversal and resource-abuse guards. */
@Singleton
class ArchiveExtractor @Inject constructor(@ApplicationContext private val context: Context) {
    data class Result(val entries: Int, val bytes: Long, val destination: String)

    suspend fun extractZip(sourceUri: String, saveTreeUri: String?, fileName: String): Result {
        val baseName = fileName.substringBeforeLast('.', fileName).ifBlank { "extracted" }
        return if (saveTreeUri == null) {
            val source = Uri.parse(sourceUri)
            val sourceFile = if (source.scheme == "file") source.path?.let(::File) else null
            if (sourceFile == null) throw IllegalArgumentException("ZIP extraction requires a local file target")
            val dest = uniqueDirectory(sourceFile.parentFile ?: context.filesDir, baseName)
            val (entries, bytes) = extractToDirectory(sourceFile, dest)
            Result(entries, bytes, dest.absolutePath)
        } else {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveTreeUri)) ?: throw IllegalArgumentException("Invalid SAF tree")
            val dirName = uniqueSafDirectoryName(tree, baseName)
            val dir = tree.createDirectory(dirName)
                ?: throw IllegalStateException("Could not create extraction directory")
            try {
                val raw = context.contentResolver.openInputStream(Uri.parse(sourceUri))
                    ?: throw IllegalStateException("Cannot open ZIP")
                val input = validateZipMagic(raw)
                val result = extractToSaf(input, dir)
                Result(result.entries, result.bytes, dir.uri.toString())
            } catch (t: Throwable) {
                runCatching { dir.delete() }
                throw t
            }
        }
    }

    /**
     * ZipInputStream treats an unreadable header as end-of-archive, so a
     * garbage/corrupt file would silently "extract" zero entries and report
     * success. Reject streams that do not begin with a ZIP signature before
     * handing them to the streaming extractor.
     */
    private fun validateZipMagic(input: InputStream): InputStream {
        val pushback = java.io.PushbackInputStream(input, 4)
        val magic = ByteArray(4)
        var off = 0
        while (off < 4) {
            val n = pushback.read(magic, off, 4 - off)
            if (n < 0) break
            off += n
        }
        if (off > 0) pushback.unread(magic, 0, off)
        val ok = (off == 4 && (magic.contentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04)) ||
            magic.contentEquals(byteArrayOf(0x50, 0x4b, 0x05, 0x06)) ||
            magic.contentEquals(byteArrayOf(0x50, 0x4b, 0x07, 0x08))))
        if (!ok) throw java.util.zip.ZipException("Not a valid ZIP archive")
        return pushback
    }

    /**
     * Local-file extraction uses [java.util.zip.ZipFile], which validates the
     * central directory on open: truncated or corrupted archives fail loudly
     * instead of producing a partial "successful" extraction.
     */
    private suspend fun extractToDirectory(sourceFile: File, dest: File): Pair<Int, Long> {
        var entries = 0
        var bytes = 0L
        dest.mkdirs()
        java.util.zip.ZipFile(sourceFile).use { zip ->
            val buffer = ByteArray(64 * 1024)
            val all = zip.entries()
            while (all.hasMoreElements()) {
                currentCoroutineContext().ensureActive()
                val entry = all.nextElement()
                if (++entries > MAX_ENTRIES) throw SecurityException("Archive contains too many entries")
                val segments = validateEntryPath(entry.name)
                if (entry.isDirectory) {
                    if (segments.isNotEmpty()) safePath(dest, segments).mkdirs()
                    continue
                }
                if (segments.isEmpty()) throw SecurityException("Unsafe archive path")
                val safe = safePath(dest, segments)
                safe.parentFile?.mkdirs()
                var entryBytes = 0L
                val compressedSize = entry.compressedSize
                zip.getInputStream(entry).use { input ->
                    safe.outputStream().use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n <= 0) break
                            bytes += n
                            entryBytes += n
                            if (bytes > MAX_UNCOMPRESSED_BYTES) throw SecurityException("Archive exceeds extraction size limit")
                            checkCompressionRatio(entryBytes, compressedSize)
                            out.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
        return entries to bytes
    }

    private suspend fun extractToSaf(input: InputStream, dest: DocumentFile): Result {
        var entries = 0
        var bytes = 0L
        val countingInput = CountingInputStream(input.buffered())
        ZipInputStream(countingInput).use { zip ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val e = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw SecurityException("Archive contains too many entries")
                val segments = validateEntryPath(e.name)
                if (e.isDirectory) {
                    if (segments.isNotEmpty()) ensureSafDir(dest, segments)
                    continue
                }
                if (segments.isEmpty()) throw SecurityException("Unsafe archive path")
                val parentDoc = ensureSafDir(dest, segments.dropLast(1))
                val name = segments.last()
                val file = parentDoc.findFile(name)
                    ?: parentDoc.createFile("application/octet-stream", name)
                    ?: throw IllegalStateException("Cannot create extracted file")
                val outputStream = context.contentResolver.openOutputStream(file.uri, "wt")
                    ?: throw IOException("Cannot open output stream for extracted file $name")
                val entryStartCompressed = countingInput.bytesRead
                var entryBytes = 0L
                outputStream.use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = zip.read(buffer)
                        if (n <= 0) break
                        bytes += n
                        entryBytes += n
                        if (bytes > MAX_UNCOMPRESSED_BYTES) throw SecurityException("Archive exceeds extraction size limit")
                        val compressedSoFar = (countingInput.bytesRead - entryStartCompressed).coerceAtLeast(1L)
                        checkCompressionRatio(entryBytes, compressedSoFar)
                        out.write(buffer, 0, n)
                    }
                }
            }
        }
        return Result(entries, bytes, dest.uri.toString())
    }

    private fun ensureSafDir(root: DocumentFile, segments: List<String>): DocumentFile {
        var cur = root
        segments.forEach { part ->
            if (part == "." || part == "..") throw SecurityException("Unsafe archive path")
            cur = cur.findFile(part)?.takeIf { it.isDirectory }
                ?: cur.createDirectory(part)
                ?: throw IllegalStateException("Cannot create directory")
        }
        return cur
    }

    private fun safePath(dest: File, segments: List<String>): File {
        val relative = segments.joinToString(File.separator)
        val out = File(dest, relative).canonicalFile
        val baseCanonical = dest.canonicalPath
        val basePrefix = if (baseCanonical.endsWith(File.separator)) baseCanonical else baseCanonical + File.separator
        if (!out.path.startsWith(basePrefix)) throw SecurityException("Archive path escaped destination")
        return out
    }

    private fun checkCompressionRatio(uncompressedBytes: Long, compressedBytes: Long) {
        if (uncompressedBytes >= RATIO_CHECK_THRESHOLD_BYTES &&
            compressedBytes > 0L &&
            uncompressedBytes / compressedBytes > MAX_COMPRESSION_RATIO
        ) {
            throw SecurityException("Archive entry exceeds safe compression ratio")
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    private fun uniqueSafDirectoryName(root: DocumentFile, base: String): String {
        var i = 0
        var name = base
        while (root.findFile(name) != null && i < 10_000) { i++; name = "$base ($i)" }
        if (root.findFile(name) != null) throw IllegalStateException("Cannot create extraction directory")
        return name
    }

    private fun uniqueDirectory(parent: File, base: String): File {
        var i = 0
        var d = File(parent, base)
        while (d.exists() && i < 10_000) { i++; d = File(parent, "$base ($i)") }
        if (d.exists()) throw IllegalStateException("Cannot create extraction directory")
        return d
    }

    companion object {
        const val MAX_ENTRIES = 10_000
        const val MAX_UNCOMPRESSED_BYTES = 5L * 1024 * 1024 * 1024
        const val MAX_COMPRESSION_RATIO = 100L
        const val RATIO_CHECK_THRESHOLD_BYTES = 1024L * 1024L

        private val WINDOWS_DRIVE_PREFIX = Regex("^[A-Za-z]:")

        /**
         * Validates a ZIP entry path consistently across local-file and SAF extraction.
         * Rejects absolute paths, Windows drive letters, control/NUL chars, and `..` traversal.
         * Returns an empty list for a benign root directory marker (`"."` or `"./"`).
         */
        internal fun validateEntryPath(raw: String): List<String> {
            if (raw.any { it.code < 0x20 || it.code == 0x7F }) {
                throw SecurityException("Unsafe archive path")
            }
            val normalized = raw.replace('\\', '/')
            if (normalized.startsWith("/") || WINDOWS_DRIVE_PREFIX.containsMatchIn(normalized)) {
                throw SecurityException("Unsafe archive path")
            }
            val rawParts = normalized.split('/')
            val cleaned = mutableListOf<String>()
            for (part in rawParts) {
                when {
                    part.isEmpty() || part == "." -> continue
                    part == ".." -> throw SecurityException("Unsafe archive path")
                    part.contains(':') -> throw SecurityException("Unsafe archive path")
                    else -> cleaned += part
                }
            }
            return cleaned
        }
    }
}
