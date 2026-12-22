package com.vertex.dm.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.vertex.dm.core.common.ConflictPolicy
import com.vertex.dm.core.common.DownloadCategory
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
 * - Public MediaStore collections for media categories when the user chooses
 *   the "public" default location.
 *
 * `MANAGE_EXTERNAL_STORAGE` is intentionally never requested.
 */
@Singleton
class StorageManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** App-private download directory; also hosts chunk temp files. */
    val privateDownloadsDir: File
        get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").apply {
            if (!exists()) mkdirs()
        }

    /** Per-download temp directory for .part files. */
    fun tempDirFor(downloadId: Long): File =
        File(context.cacheDir, "parts/$downloadId").apply { if (!exists()) mkdirs() }

    fun freeBytesAtPrivateDir(): Long = privateDownloadsDir.usableSpace

    fun freeBytesAtTree(treeUri: String?): Long {
        if (treeUri == null) return freeBytesAtPrivateDir()
        return runCatching {
            val file = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: return 0L
            // DocumentFile has no direct stat; fall back to global external storage.
            val stat = android.os.StatFs(Environment.getExternalStorageDirectory().absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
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
        sourceUrl: String? = null,
        folderTemplate: String = "category",
    ): DownloadTarget {
        if (saveLocationTreeUri != null) {
            return DownloadTarget.SafDocument(
                treeUri = saveLocationTreeUri,
                fileName = fileName,
                mimeType = mimeType,
            )
        }
        val subPath = resolveSubfolderPath(category, sourceUrl, folderTemplate)
        val subDir = File(privateDownloadsDir, subPath).apply {
            if (!exists()) mkdirs()
        }
        return DownloadTarget.AppPrivate(directory = subDir, fileName = fileName)
    }

    /** True when file size meets/exceeds the 4 GiB FAT32 limit on removable/external SAF storage (CORE-13). */
    fun mayExceedFat32Limit(totalBytes: Long, saveLocationTreeUri: String?): Boolean =
        totalBytes >= FAT32_MAX_FILE_BYTES && saveLocationTreeUri != null

    /** Soft-trash directory inside app-private downloads for Recycle Bin recovery (FILE-06). */
    val trashDir: File
        get() = File(privateDownloadsDir, ".trash").apply { if (!exists()) mkdirs() }

    /** Moves an app-private file into `.trash/<downloadId>_<name>` and returns its trash `file://` URI. */
    fun moveToTrash(downloadId: Long, fileUri: String): String? = runCatching {
        val parsed = Uri.parse(fileUri)
        if (parsed.scheme != "file") return@runCatching null
        val source = parsed.path?.let(::File) ?: return@runCatching null
        if (!source.exists()) return@runCatching null
        val dest = File(trashDir, "${downloadId}_${FileNameParser.sanitize(source.name)}")
        if (source.renameTo(dest)) {
            Uri.fromFile(dest).toString()
        } else {
            source.copyTo(dest, overwrite = true)
            source.delete()
            Uri.fromFile(dest).toString()
        }
    }.getOrNull()

    /** Restores a trashed app-private file back into its category folder and returns the new `file://` URI. */
    fun restoreFromTrash(trashUri: String, category: DownloadCategory, originalName: String): String? = runCatching {
        val parsed = Uri.parse(trashUri)
        val src = parsed.path?.let(::File) ?: return@runCatching null
        if (!src.exists()) return@runCatching null
        val destDir = File(privateDownloadsDir, category.name.lowercase()).apply { mkdirs() }
        val safeName = FileNameParser.sanitize(originalName)
        var dest = File(destDir, safeName)
        if (dest.exists()) dest = uniqueFile(destDir, safeName)
        if (src.renameTo(dest)) {
            Uri.fromFile(dest).toString()
        } else {
            src.copyTo(dest, overwrite = true)
            src.delete()
            Uri.fromFile(dest).toString()
        }
    }.getOrNull()

    private fun resolveSubfolderPath(
        category: DownloadCategory,
        sourceUrl: String?,
        template: String,
    ): String {
        val cat = category.name.lowercase()
        val domain = runCatching {
            sourceUrl?.let { java.net.URI(it).host?.lowercase() }
        }.getOrNull()?.replace(Regex("[^a-z0-9._-]"), "_")?.take(64)?.ifBlank { null } ?: "direct"
        val date = java.time.LocalDate.now().toString()
        val resolved = when (template.trim().lowercase()) {
            "domain" -> domain
            "date" -> date
            "category_domain" -> "$cat/$domain"
            "category_date" -> "$cat/$date"
            "flat" -> ""
            else -> template
                .replace("{category}", cat)
                .replace("{domain}", domain)
                .replace("{date}", date)
                .let { if (it == template && template != "category") cat else it }
        }
        val safeParts = resolved.split('/', '\\')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." && !it.contains("..") }
        return if (safeParts.isEmpty()) cat else safeParts.joinToString(File.separator)
    }

    /**
     * Creates the destination (file/SAF document/MediaStore entry) honoring
     * the file-exists [policy]: OVERWRITE replaces, AUTO_RENAME keeps both
     * ("name (1).ext"), ASK degrades to AUTO_RENAME once the download already
     * runs in the background (the ask happens in the add-download UI).
     */
    fun prepareTarget(
        target: DownloadTarget,
        policy: ConflictPolicy = ConflictPolicy.AUTO_RENAME,
    ): DownloadTarget.Prepared = when (target) {
        is DownloadTarget.AppPrivate -> {
            val dirCanonical = target.directory.canonicalPath
            val dirPrefix = if (dirCanonical.endsWith(File.separator)) dirCanonical else dirCanonical + File.separator
            var file = target.file
            require(file.canonicalPath.startsWith(dirPrefix)) {
                "Target file escapes destination directory"
            }
            if (file.exists() && policy != ConflictPolicy.OVERWRITE) {
                file = uniqueFile(target.directory, target.fileName)
            }
            require(file.canonicalPath.startsWith(dirPrefix)) {
                "Target file escapes destination directory"
            }
            if (file.exists()) file.delete()
            file.parentFile?.mkdirs()
            file.createNewFile()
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

        is DownloadTarget.MediaStoreEntry -> {
            val uri = insertMediaStore(target)
            DownloadTarget.Prepared(target, uri.toString(), target.fileName)
        }
    }

    /** True if the destination already has a file with this name. */
    fun targetExists(target: DownloadTarget): Boolean = when (target) {
        is DownloadTarget.AppPrivate -> target.file.exists()
        is DownloadTarget.SafDocument ->
            DocumentFile.fromTreeUri(context, Uri.parse(target.treeUri))
                ?.findFile(target.fileName) != null
        is DownloadTarget.MediaStoreEntry -> false // unique MediaStore URIs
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
        validateExportSegment(rootName)
        if (treeUri == null) {
            val torrentsBase = File(privateDownloadsDir, "torrents").apply { mkdirs() }
            val baseCanonical = torrentsBase.canonicalPath
            val basePrefix = if (baseCanonical.endsWith(File.separator)) baseCanonical else baseCanonical + File.separator
            val initialCandidate = File(torrentsBase, rootName)
            require(initialCandidate.canonicalPath.startsWith(basePrefix)) {
                "Torrent export destination escapes base directory"
            }
            val root = initialCandidate.let { candidate ->
                if (!candidate.exists() || policy == ConflictPolicy.OVERWRITE) {
                    if (candidate.exists()) candidate.deleteRecursively()
                    candidate
                } else {
                    uniqueDirectory(torrentsBase, candidate.name)
                }
            }
            require(root.canonicalPath.startsWith(basePrefix)) {
                "Torrent export destination escapes base directory"
            }
            root.parentFile?.mkdirs()
            if (!sourceDirectory.renameTo(root)) {
                copyDirectory(sourceDirectory, root, basePrefix)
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

    private fun validateExportSegment(segment: String) {
        require(
            segment.isNotBlank() &&
                segment != "." &&
                segment != ".." &&
                !segment.contains('/') &&
                !segment.contains('\\') &&
                !segment.contains("..") &&
                segment.none { it.code < 0x20 || it.code == 0x7F },
        ) {
            "Invalid torrent export name: $segment"
        }
    }

    private fun copyDirectory(source: File, destination: File, allowedBasePrefix: String) {
        require(destination.canonicalPath.startsWith(allowedBasePrefix)) {
            "Torrent export destination escapes base directory"
        }
        destination.mkdirs()
        source.listFiles().orEmpty().forEach { child ->
            validateExportSegment(child.name)
            val out = File(destination, child.name)
            require(out.canonicalPath.startsWith(allowedBasePrefix)) {
                "Torrent export entry escapes base directory"
            }
            if (child.isDirectory) copyDirectory(child, out, allowedBasePrefix)
            else child.inputStream().buffered().use { input -> out.outputStream().buffered().use { input.copyTo(it, 256 * 1024) } }
        }
    }

    private fun copyDirectoryToSaf(source: File, destination: DocumentFile) {
        source.listFiles().orEmpty().forEach { child ->
            validateExportSegment(child.name)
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
        is DownloadTarget.AppPrivate -> Uri.parse(prepared.uri).path?.let { File(it).delete() } ?: false
        is DownloadTarget.SafDocument -> {
            val singleDeleted = runCatching {
                DocumentFile.fromSingleUri(context, Uri.parse(prepared.uri))?.delete() == true
            }.getOrDefault(false)
            if (singleDeleted) {
                true
            } else {
                DocumentFile.fromTreeUri(context, Uri.parse(t.treeUri))
                    ?.findFile(prepared.displayName)?.delete() ?: false
            }
        }
        is DownloadTarget.MediaStoreEntry ->
            context.contentResolver.delete(Uri.parse(prepared.uri), null, null) > 0
    }

    fun fileExistsAndSize(prepared: DownloadTarget.Prepared): Long = runCatching {
        when (prepared.target) {
            is DownloadTarget.AppPrivate -> File(Uri.parse(prepared.uri).path!!).let {
                if (it.exists()) it.length() else -1L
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

    private fun insertMediaStore(target: DownloadTarget.MediaStoreEntry): Uri {
        val resolver = context.contentResolver
        val collectionUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            when (target.collection) {
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY).toString() ->
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else -> Uri.parse(target.collection)
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, target.fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, target.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, target.relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        return resolver.insert(collectionUri, values)
            ?: throw IOException("MediaStore insert failed")
    }

    /** Marks a MediaStore file complete after successful assembly. */
    fun finalizeMediaStore(prepared: DownloadTarget.Prepared) {
        val target = prepared.target
        if (target is DownloadTarget.MediaStoreEntry &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        ) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(
                Uri.parse(prepared.uri),
                values,
                null,
                null,
            )
        }
    }

    companion object {
        /** FAT32 maximum single-file size (4 GiB - 1 byte). */
        const val FAT32_MAX_FILE_BYTES: Long = 4L * 1024 * 1024 * 1024 - 1L

        fun mediaCollectionFor(category: DownloadCategory): String =
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY).toString()

        fun relativePathFor(category: DownloadCategory): String = when (category) {
            DownloadCategory.VIDEO -> Environment.DIRECTORY_MOVIES + "/Vertex"
            DownloadCategory.MUSIC -> Environment.DIRECTORY_MUSIC + "/Vertex"
            DownloadCategory.IMAGE -> Environment.DIRECTORY_PICTURES + "/Vertex"
            else -> Environment.DIRECTORY_DOWNLOADS + "/Vertex"
        }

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

