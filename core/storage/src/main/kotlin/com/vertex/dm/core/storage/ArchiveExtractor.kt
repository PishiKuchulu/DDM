package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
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
            val sourceFile = if (source.scheme == "file") {
                val path = source.path ?: throw IllegalArgumentException("ZIP file URI has no path")
                File(path)
            } else {
                null
            }
            if (sourceFile == null) throw IllegalArgumentException("ZIP extraction requires a local file target")
            val dest = uniqueDirectory(sourceFile.parentFile ?: context.filesDir, baseName)
            val (entries, bytes) = extractToDirectory(sourceFile, dest)
            Result(entries, bytes, dest.absolutePath)
        } else {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(saveTreeUri)) ?: throw IllegalArgumentException("Invalid SAF tree")
            val dirName = uniqueSafDirectoryName(tree, baseName)
            val dir = tree.createDirectory(dirName)
                ?: throw IllegalStateException("Could not create extraction directory")
            // The stream is closed by use even when magic validation throws.
            val result = context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { raw ->
                extractToSaf(validateZipMagic(raw), dir)
            } ?: throw IllegalStateException("Cannot open ZIP")
            Result(result.entries, result.bytes, dir.uri.toString())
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
        var entries = 0; var bytes = 0L
        dest.mkdirs()
        java.util.zip.ZipFile(sourceFile).use { zip ->
            val buffer = ByteArray(64 * 1024)
            val all = zip.entries()
            while (all.hasMoreElements()) {
                currentCoroutineContext().ensureActive()
                val entry = all.nextElement()
                if (++entries > MAX_ENTRIES) throw SecurityException("Archive contains too many entries")
                val safe = safePath(dest, entry.name)
                if (entry.isDirectory) { safe.mkdirs(); continue }
                safe.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input ->
                    safe.outputStream().use { out ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer); if (n <= 0) break
                            bytes += n
                            if (bytes > MAX_UNCOMPRESSED_BYTES) throw SecurityException("Archive exceeds extraction size limit")
                            out.write(buffer, 0, n)
                        }
                    }
                }
            }
        }
        return entries to bytes
    }

    private suspend fun extractToSaf(input: InputStream, dest: DocumentFile): Result {
        var entries=0; var bytes=0L
        ZipInputStream(input.buffered()).use { zip ->
            val buffer=ByteArray(64*1024)
            while(true){
                currentCoroutineContext().ensureActive()
                val e=zip.nextEntry ?: break
                if(++entries>MAX_ENTRIES) throw SecurityException("Archive contains too many entries")
                val normalized=e.name.replace('\\','/')
                if(normalized.startsWith("/") || normalized.split('/').any { it==".." }) throw SecurityException("Unsafe archive path")
                if(e.isDirectory){ ensureSafDir(dest, normalized.trimEnd('/')); continue }
                val parent=normalized.substringBeforeLast('/', "")
                val name=normalized.substringAfterLast('/')
                val parentDoc=ensureSafDir(dest,parent)
                val file=parentDoc.findFile(name) ?: parentDoc.createFile("application/octet-stream",name) ?: throw IllegalStateException("Cannot create extracted file")
                val out = context.contentResolver.openOutputStream(file.uri,"wt")
                    ?: throw IllegalStateException("Cannot open extracted file for writing")
                out.use { outStream ->
                    while(true){ currentCoroutineContext().ensureActive(); val n=zip.read(buffer); if(n<=0) break; bytes+=n; if(bytes>MAX_UNCOMPRESSED_BYTES) throw SecurityException("Archive exceeds extraction size limit"); outStream.write(buffer,0,n) }
                }
            }
        }
        return Result(entries,bytes,dest.uri.toString())
    }

    private fun ensureSafDir(root: DocumentFile, path: String): DocumentFile {
        if(path.isBlank()) return root
        var cur=root
        path.split('/').filter { it.isNotBlank() }.forEach { part ->
            if(part=="." || part=="..") throw SecurityException("Unsafe archive path")
            cur = cur.findFile(part)?.takeIf { it.isDirectory } ?: cur.createDirectory(part) ?: throw IllegalStateException("Cannot create directory")
        }
        return cur
    }

    private fun safePath(dest: File, raw: String): File {
        val normalized=raw.replace('\\','/')
        if(normalized.startsWith("/") || normalized.split('/').any { it==".." }) throw SecurityException("Unsafe archive path")
        val out=File(dest,normalized).canonicalFile
        if(!out.path.startsWith(dest.canonicalPath + File.separator)) throw SecurityException("Archive path escaped destination")
        return out
    }

    private fun uniqueSafDirectoryName(root: DocumentFile, base: String): String {
        var i = 0
        var name = base
        while (root.findFile(name) != null && i < 10_000) { i++; name = "$base ($i)" }
        if (root.findFile(name) != null) throw IllegalStateException("Cannot create extraction directory")
        return name
    }

    private fun uniqueDirectory(parent: File, base: String): File {
        var i=0; var d=File(parent,base)
        while(d.exists() && i<10000){ i++; d=File(parent,"$base ($i)") }
        if(d.exists()) throw IllegalStateException("Cannot create extraction directory")
        return d
    }

    companion object { const val MAX_ENTRIES=10_000; const val MAX_UNCOMPRESSED_BYTES=5L*1024*1024*1024 }
}
