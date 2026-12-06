package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
import com.vertex.dm.core.common.cache.CacheLocationResolver
import com.vertex.dm.core.common.cache.CacheLocationSource
import com.vertex.dm.core.storage.model.DownloadTarget
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves where a file should be written and opens streams to it.
 *
 * Storage strategy (scoped-storage compliant):
 * - Default: app-specific external "Downloads" dir — no permission needed.
 * - User-selected SAF folder — full control, persisted tree uri.
 *
 * `MANAGE_EXTERNAL_STORAGE` is intentionally never requested.
 */
@Singleton
class StorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cacheLocation: CacheLocationSource,
    private val partStore: PartStore,
) {

    /** App-private download directory; also hosts chunk temp files. */
    val privateDownloadsDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply {
            if (!exists()) mkdirs()
        }

    /**
     * Per-download temp directory for .part files, under the user's chosen
     * cache location. When the entry already exists under a previous
     * location (download started before a switch), that directory is
     * returned so cleanup touches the files that actually exist.
     */
    fun tempDirFor(downloadId: Long): File =
        CacheLocationResolver.entryDir(
            cacheLocation.partsRoot(),
            cacheLocation.allPartsRoots().filter { it != cacheLocation.partsRoot() },
            downloadId,
        ).apply { if (!exists()) mkdirs() }

    /** The parts root new downloads use (for cache-size display and cleanup). */
    fun partsRoot(): File = cacheLocation.partsRoot()

    /** Chunk-part store: File roots, plus the user-picked SAF folder when set. */
    fun parts(): PartStore = partStore

    /** Creates the empty part for a new chunk in the current direct store. */
    fun newPartLocator(downloadId: Long, chunkIndex: Int): String =
        partStore.newPartLocator(downloadId, chunkIndex)

    /** Sequential read of a chunk part, for assembly. */
    fun openPartInput(locator: String): InputStream = partStore.openPartInput(locator)

    /** True when a SAF folder is configured but currently unreachable (new parts fall back to internal storage). */
    fun isSafPartsFallbackActive(): Boolean = partStore.isSafFallbackActive()

    fun freeBytesAtPrivateDir(): Long = privateDownloadsDir.usableSpace

    fun freeBytesAtTree(treeUri: String?): Long {
        if (treeUri == null) return freeBytesAtPrivateDir()
        val uri = runCatching { Uri.parse(treeUri) }.getOrNull() ?: return 0L
        // ExternalStorageProvider encodes the volume in the tree document id:
        // "primary:..." lives on primary external storage, "<uuid>:..." on
        // another volume. Only a primary tree may use the StatFs fallback.
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        if (docId != null && docId.substringBefore(':') == "primary") {
            return runCatching {
                val stat = android.os.StatFs(Environment.getExternalStorageDirectory().absolutePath)
                stat.availableBytes
            }.getOrDefault(0L)
        }
        // Non-primary tree: measure its own volume with fstatvfs on a
        // descriptor from the tree (or one of its files). When neither opens,
        // the free space is unknown — return 0 rather than report the
        // primary volume, which could be a different disk entirely.
        val probeUris = runCatching {
            val tree = DocumentFile.fromTreeUri(context, uri)
            listOf(uri) + (tree?.listFiles().orEmpty().firstOrNull { it.isFile }?.uri?.let { listOf(it) }.orEmpty())
        }.getOrDefault(listOf(uri))
        for (probe in probeUris) {
            val bytes = runCatching {
                context.contentResolver.openFileDescriptor(probe, "r")?.use { pfd ->
                    val st = android.system.Os.fstatvfs(pfd.fileDescriptor)
                    st.f_bavail * st.f_frsize
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        return 0L
    }

    /**
     * Decides the write target for a download.
     * SAF tree uri wins; otherwise app-private dir by category subfolder.
     */
    fun resolveTarget(
        fileName: String,
        mimeType: String?,
        category: DownloadCategory,
        saveLocationTreeUri: String?,
    ): DownloadTarget {
        if (saveLocationTreeUri != null) {
            return DownloadTarget.SafDocument(
                treeUri = saveLocationTreeUri,
                fileName = fileName,
                mimeType = mimeType,
            )
        }
        val subDir = File(privateDownloadsDir, category.name.lowercase()).apply {
            if (!exists()) mkdirs()
        }
        return DownloadTarget.AppPrivate(directory = subDir, fileName = fileName)
    }

    /**
     * Creates the destination (file/SAF document) honoring
     * the file-exists [policy]: OVERWRITE replaces, AUTO_RENAME keeps both
     * ("name (1).ext"), ASK degrades to AUTO_RENAME once the download already
     * runs in the background (the ask happens in the add-download UI).
     */
    fun prepareTarget(
        target: DownloadTarget,
        policy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    ): DownloadTarget.Prepared = when (target) {
        is DownloadTarget.AppPrivate -> {
            var file = target.file
            if (file.exists() && policy != ConflictPolicy.OVERWRITE) {
                file = uniqueFile(target.directory, target.fileName)
            }
            file.parentFile?.mkdirs()
            // createNewFile is the atomic check: it only succeeds when the
            // file did not exist. On a lost race, retry with a fresh unique
            // name (or replace, for OVERWRITE) instead of trusting exists().
            while (true) {
                if (file.createNewFile()) break
                if (policy == ConflictPolicy.OVERWRITE) {
                    if (!file.delete() || !file.createNewFile()) {
                        throw IOException("Could not replace ${file.name}")
                    }
                    break
                }
                file = uniqueFile(target.directory, target.fileName)
            }
            DownloadTarget.Prepared(target, Uri.fromFile(file).toString(), file.name)
        }

        is DownloadTarget.SafDocument -> {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(target.treeUri))
                ?: throw IOException("Invalid SAF folder")
            var name = target.fileName
            if (policy != ConflictPolicy.OVERWRITE) {
                tree.findFile(name)?.let { name = uniqueSafName(tree, name) }
            }
            // Overwrite semantics: remove a same-named file, then create fresh.
            tree.findFile(name)?.delete()
            val doc = tree.createFile(
                target.mimeType ?: "application/octet-stream",
                name,
            ) ?: throw IOException("Could not create file in SAF folder")
            DownloadTarget.Prepared(target, doc.uri.toString(), name)
        }

        // MediaStore destinations were removed: resolveTarget never creates
        // them, so reaching here means a stale caller.
        else -> throw UnsupportedOperationException("MediaStore destinations are not supported")
    }

    /** True if the destination already has a file with this name. */
    fun targetExists(target: DownloadTarget): Boolean = when (target) {
        is DownloadTarget.AppPrivate -> target.file.exists()
        is DownloadTarget.SafDocument ->
            DocumentFile.fromTreeUri(context, Uri.parse(target.treeUri))
                ?.findFile(target.fileName) != null
        else -> throw UnsupportedOperationException("MediaStore destinations are not supported")
    }

    /** "photo.jpg" → "photo (1).jpg", "photo (1).jpg" → "photo (2).jpg", … */
    internal fun uniqueFileName(base: String, attempt: Int): String =
        uniqueNameForAttempt(base, attempt)

    private fun uniqueFile(directory: File, fileName: String): File {
        var attempt = 1
        while (attempt < 10_000) {
            val candidate = File(directory, uniqueFileName(fileName, attempt))
            if (!candidate.exists()) return candidate
            attempt++
        }
        throw IOException("Could not find a free file name for $fileName")
    }

    private fun uniqueSafName(tree: DocumentFile, fileName: String): String {
        var attempt = 1
        while (attempt < 10_000) {
            val candidate = uniqueFileName(fileName, attempt)
            if (tree.findFile(candidate) == null) return candidate
            attempt++
        }
        throw IOException("Could not find a free file name for $fileName")
    }

    /**
     * Applies an HTTP Last-Modified timestamp to file-system backed targets.
     * SAF providers are intentionally left untouched because they do not expose
     * a portable cross-provider timestamp mutation API.
     */
    fun applyServerLastModified(prepared: DownloadTarget.Prepared, lastModified: String?): Boolean {
        if (lastModified.isNullOrBlank()) return false
        val millis = runCatching {
            java.time.ZonedDateTime.parse(
                lastModified,
                java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME,
            ).toInstant().toEpochMilli()
        }.getOrNull() ?: return false
        val target = prepared.target
        if (target !is DownloadTarget.AppPrivate) return false
        val path = Uri.parse(prepared.uri).path ?: return false
        return File(path).setLastModified(millis)
    }

    fun openOutput(prepared: DownloadTarget.Prepared): OutputStream =
        context.contentResolver.openOutputStream(Uri.parse(prepared.uri), "wt")
            ?: throw IOException("Cannot open output stream for ${prepared.uri}")


    /**
     * Publishes a completed torrent directory to the user's selected storage.
     * jlibtorrent requires a filesystem path while downloading; this method is
     * the scoped-storage bridge that makes SAF destinations usable after the
     * native engine finishes.
     */
    fun exportDirectory(
        sourceDirectory: File,
        treeUri: String?,
        rootName: String,
        policy: ConflictPolicy,
    ): String {
        require(sourceDirectory.isDirectory) { "Torrent output directory is missing" }
        if (treeUri == null) {
            val root = File(File(privateDownloadsDir, "torrents"), rootName).let { candidate ->
                if (!candidate.exists() || policy == ConflictPolicy.OVERWRITE) {
                    if (candidate.exists()) candidate.deleteRecursively()
                    candidate
                } else {
                    val parent = candidate.parentFile
                        ?: throw IllegalStateException("Torrent target has no parent directory")
                    uniqueDirectory(parent, candidate.name)
                }
            }
            root.parentFile?.mkdirs()
            if (!sourceDirectory.renameTo(root)) {
                copyDirectory(sourceDirectory, root)
                sourceDirectory.deleteRecursively()
            }
            return Uri.fromFile(root).toString()
        }

        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri))
            ?: throw IOException("Invalid SAF folder")
        val destinationName = if (policy == ConflictPolicy.OVERWRITE) {
            rootName
        } else {
            if (tree.findFile(rootName) == null) rootName else uniqueSafDirectoryName(tree, rootName)
        }
        tree.findFile(destinationName)?.delete()
        val destination = tree.createDirectory(destinationName)
            ?: throw IOException("Could not create torrent destination")
        return try {
            copyDirectoryToSaf(sourceDirectory, destination)
            destination.uri.toString()
        } catch (error: Throwable) {
            runCatching { destination.delete() }
            throw error
        }
    }

    private fun copyDirectory(source: File, destination: File) {
        destination.mkdirs()
        source.listFiles().orEmpty().forEach { child ->
            val out = File(destination, child.name)
            if (child.isDirectory) copyDirectory(child, out)
            else child.inputStream().buffered().use { input -> out.outputStream().buffered().use { input.copyTo(it, 256 * 1024) } }
        }
    }

    private fun copyDirectoryToSaf(source: File, destination: DocumentFile) {
        source.listFiles().orEmpty().forEach { child ->
            if (child.isDirectory) {
                val dir = destination.createDirectory(child.name)
                    ?: throw IOException("Could not create torrent directory ${child.name}")
                copyDirectoryToSaf(child, dir)
            } else {
                val file = destination.createFile("application/octet-stream", child.name)
                    ?: throw IOException("Could not create torrent file ${child.name}")
                context.contentResolver.openOutputStream(file.uri, "wt")?.use { output ->
                    child.inputStream().buffered().use { input -> input.copyTo(output, 256 * 1024) }
                } ?: throw IOException("Could not open torrent output ${child.name}")
            }
        }
    }

    private fun uniqueDirectory(parent: File, base: String): File {
        var attempt = 1
        while (attempt < 10_000) {
            val candidate = File(parent, "$base ($attempt)")
            if (!candidate.exists()) return candidate
            attempt++
        }
        throw IOException("Could not find a free torrent directory name")
    }

    private fun uniqueSafDirectoryName(root: DocumentFile, base: String): String {
        var attempt = 1
        while (attempt < 10_000) {
            val candidate = "$base ($attempt)"
            if (root.findFile(candidate) == null) return candidate
            attempt++
        }
        throw IOException("Could not find a free torrent directory name")
    }

    fun openInput(prepared: DownloadTarget.Prepared): InputStream =
        context.contentResolver.openInputStream(Uri.parse(prepared.uri))
            ?: throw IOException("Cannot open input stream for ${prepared.uri}")

    fun delete(prepared: DownloadTarget.Prepared): Boolean = when (val t = prepared.target) {
        is DownloadTarget.AppPrivate -> {
            val path = Uri.parse(prepared.uri).path ?: return false
            File(path).delete()
        }
        is DownloadTarget.SafDocument ->
            DocumentFile.fromTreeUri(context, Uri.parse(t.treeUri))
                ?.findFile(t.fileName)?.delete() ?: false
        else -> throw UnsupportedOperationException("MediaStore destinations are not supported")
    }

    fun fileExistsAndSize(prepared: DownloadTarget.Prepared): Long = runCatching {
        when (prepared.target) {
            is DownloadTarget.AppPrivate -> {
                val path = Uri.parse(prepared.uri).path ?: return@runCatching -1L
                File(path).let {
                    if (it.exists()) it.length() else -1L
                }
            }
            else -> openInput(prepared).use { stream ->
                var total = 0L
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                }
                total
            }
        }
    }.getOrDefault(-1L)

    companion object {
        /** Pure naming rule, isolated so it can be unit-tested without Context. */
        fun uniqueNameForAttempt(base: String, attempt: Int): String {
            val dot = base.lastIndexOf('.')
            return if (dot > 0) {
                base.substring(0, dot) + " ($attempt)" + base.substring(dot)
            } else {
                "$base ($attempt)"
            }
        }
    }
}

