package com.vertex.dm.core.storage

import android.content.Context
import com.vertex.dm.core.common.cache.CacheLocationSource
import com.vertex.dm.core.common.cache.CacheMaintenance
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/** Factory for the app-wide [PartStore]. */
object PartStores {

    fun create(
        context: Context,
        cacheLocation: CacheLocationSource,
        accessor: SafTreeAccessor = DocumentFileSafTreeAccessor(context),
    ): PartStore = DispatchingPartStore(cacheLocation, accessor)
}

/**
 * [PartStore] over two backings: plain files under the volume parts roots,
 * and — when the user picked a folder — SAF documents under that folder's
 * `parts/` directory. The chunk row's locator decides which backing answers:
 * `content://` Uris go to SAF, anything else is a filesystem path.
 *
 * The SAF folder is an overlay for DIRECT downloads only. Torrent work dirs
 * and HLS/DASH segment parts never enter it: libtorrent and the manifest
 * downloader both need real filesystem paths.
 */
internal class DispatchingPartStore(
    private val cacheLocation: CacheLocationSource,
    private val accessor: SafTreeAccessor,
) : PartStore {

    private companion object {
        const val PARTS_DIR_NAME = "parts"
        const val PART_MIME_TYPE = "application/octet-stream"
    }

    private fun folderUri(): String? = cacheLocation.customFolderUri()

    /** The picked folder's root, or null when it cannot be opened (revoked permission, removed storage). */
    private fun safRoot(): SafTree? {
        val uri = folderUri() ?: return null
        return accessor.rootTree(uri)
    }

    private fun safPartsDir(create: Boolean): SafTree? {
        val root = safRoot() ?: return null
        return root.findDir(PARTS_DIR_NAME)
            ?: if (create) root.createDir(PARTS_DIR_NAME) else null
    }

    private fun safEntryDir(downloadId: Long, create: Boolean): SafTree? {
        val parts = safPartsDir(create) ?: return null
        val name = downloadId.toString()
        return parts.findDir(name) ?: if (create) parts.createDir(name) else null
    }

    private fun filePartsRoots(): List<File> = cacheLocation.allPartsRoots()

    private fun currentFilePartsRoot(): File = cacheLocation.partsRoot()

    /**
     * The store new DIRECT parts go to, or null when the SAF folder is unusable.
     * Availability is the folder root opening — not the `parts/` dir existing:
     * a freshly picked folder has no `parts/` dir yet, and it must still count
     * as usable or every first pick would wrongly fall back to internal storage.
     */
    private fun safAvailable(): Boolean = safRoot() != null

    override fun isSafFallbackActive(): Boolean =
        folderUri() != null && !safAvailable()

    override fun newPartLocator(downloadId: Long, chunkIndex: Int): String {
        val name = PartFileNames.fileNameFor(downloadId, chunkIndex)
        runCatching {
            val entry = safEntryDir(downloadId, create = true)
            val doc = entry?.createFile(name, PART_MIME_TYPE)
            if (doc != null) return doc.uriString
        }
        val dir = File(currentFilePartsRoot(), downloadId.toString()).apply { mkdirs() }
        val file = File(dir, name)
        runCatching { file.createNewFile() }
        return file.absolutePath
    }

    override fun openPart(
        downloadId: Long,
        chunkIndex: Int,
        locator: String,
        create: Boolean,
    ): PartStore.OpenedPart {
        if (locator.startsWith("content://")) {
            val existing = accessor.document(locator)
            if (existing != null) return PartStore.OpenedPart(existing.openPart(), locator)
            if (!create) throw FileNotFoundException("Missing part $locator")
            val name = PartFileNames.fileNameFor(downloadId, chunkIndex)
            val doc = safEntryDir(downloadId, create = true)?.createFile(name, PART_MIME_TYPE)
                ?: throw FileNotFoundException("Cannot recreate part $locator")
            return PartStore.OpenedPart(doc.openPart(), doc.uriString)
        }
        val file = File(locator)
        if (create) {
            file.parentFile?.mkdirs()
            runCatching { file.createNewFile() }
        } else if (!file.exists()) {
            throw FileNotFoundException("Missing part file $locator")
        }
        val raf = RandomAccessFile(file, "rw")
        return PartStore.OpenedPart(
            ChannelSeekablePart(raf.channel, raf.channel) { runCatching { raf.close() } },
            locator,
        )
    }

    override fun openPartInput(locator: String): InputStream =
        SeekablePartInputStream(openPart(locator, create = false))

    override fun deletePart(locator: String) {
        if (locator.startsWith("content://")) {
            runCatching { accessor.document(locator)?.delete() }
        } else {
            runCatching { File(locator).delete() }
        }
    }

    override fun deleteEntry(downloadId: Long) {
        filePartsRoots().forEach { root ->
            runCatching { File(root, downloadId.toString()).deleteRecursively() }
        }
        runCatching { safEntryDir(downloadId, create = false)?.delete() }
    }

    override fun entryExists(downloadId: Long): Boolean {
        if (filePartsRoots().any { File(it, downloadId.toString()).exists() }) return true
        return safEntryDir(downloadId, create = false) != null
    }

    override fun listEntryIds(): List<Long> {
        val ids = mutableSetOf<Long>()
        filePartsRoots().forEach { root ->
            root.listFiles().orEmpty().forEach { child ->
                child.name.toLongOrNull()?.let { ids += it }
            }
        }
        safPartsDir(create = false)?.listEntries().orEmpty().forEach { entry ->
            if (entry.isDirectory) entry.name.toLongOrNull()?.let { ids += it }
        }
        return ids.toList()
    }

    override fun totalSizeBytes(): Long {
        var total = CacheMaintenance.totalSizeBytes(filePartsRoots())
        safPartsDir(create = false)?.let { total += safDirSize(it) }
        return total
    }

    private fun safDirSize(tree: SafTree): Long {
        var total = 0L
        tree.listEntries().forEach { entry ->
            total += if (entry.isDirectory) {
                tree.findDir(entry.name)?.let { safDirSize(it) } ?: 0L
            } else {
                entry.sizeBytes
            }
        }
        return total
    }

    override fun isLocatorReachable(locator: String): Boolean {
        if (locator.startsWith("content://")) return safAvailable()
        val parent = File(locator).parentFile ?: return false
        return parent.isDirectory
    }

    override fun migrateIdleDirectEntries(
        isActive: (Long) -> Boolean,
        isDirect: (Long) -> Boolean,
        useSaf: Boolean,
    ): CacheMaintenance.MoveOutcome {
        var moved = 0
        var skipped = 0
        val failed = mutableListOf<String>()
        // Entries currently in the SAF folder move back to files when the
        // folder is no longer the current store (cleared or unavailable).
        if (!useSaf) {
            val parts = safPartsDir(create = false)
            parts?.listEntries().orEmpty().forEach { entry ->
                val id = entry.takeIf { it.isDirectory }?.name?.toLongOrNull() ?: return@forEach
                if (isActive(id)) {
                    skipped++
                    return@forEach
                }
                if (!isDirect(id)) return@forEach
                if (copySafEntryToFile(id)) moved++ else failed += id.toString()
            }
        }
        // File entries move into the SAF folder when it is the current store.
        if (useSaf) {
            filePartsRoots().forEach { root ->
                root.listFiles().orEmpty().forEach { child ->
                    val id = child.name.toLongOrNull() ?: return@forEach
                    if (!child.isDirectory) return@forEach
                    if (isActive(id)) {
                        skipped++
                        return@forEach
                    }
                    if (!isDirect(id)) return@forEach
                    if (copyFileEntryToSaf(id, child)) moved++ else failed += id.toString()
                }
            }
        }
        return CacheMaintenance.MoveOutcome(moved, skipped, failed)
    }

    private fun copySafEntryToFile(id: Long): Boolean {
        val entryDir = safEntryDir(id, create = false) ?: return false
        val destDir = File(currentFilePartsRoot(), id.toString())
        if (destDir.exists()) return false
        destDir.mkdirs()
        var ok = true
        entryDir.listEntries().forEach { entry ->
            if (entry.isDirectory) return@forEach
            val doc = entryDir.findFile(entry.name) ?: run { ok = false; return@forEach }
            val target = File(destDir, entry.name)
            runCatching {
                doc.openPart().use { part ->
                    target.outputStream().buffered().use { out ->
                        copyPartToStream(part, out)
                    }
                }
                if (target.length() != doc.length()) ok = false
            }.onFailure { ok = false }
        }
        if (!ok) {
            destDir.deleteRecursively()
            return false
        }
        entryDir.delete()
        return true
    }

    private fun copyFileEntryToSaf(id: Long, sourceDir: File): Boolean {
        val entryDir = safEntryDir(id, create = true) ?: return false
        var ok = true
        sourceDir.listFiles().orEmpty().forEach { file ->
            if (!file.isFile) return@forEach
            runCatching {
                val doc = entryDir.createFile(file.name, PART_MIME_TYPE) ?: run {
                    ok = false
                    return@forEach
                }
                doc.openPart().use { part ->
                    file.inputStream().buffered().use { input ->
                        copyStreamToPart(input, part)
                    }
                }
                if (doc.length() != file.length()) ok = false
            }.onFailure { ok = false }
        }
        if (!ok) {
            entryDir.delete()
            return false
        }
        sourceDir.deleteRecursively()
        return true
    }

    private fun copyPartToStream(part: SeekablePart, out: java.io.OutputStream) {
        val buffer = ByteArray(256 * 1024)
        part.seek(0)
        while (true) {
            val read = part.read(buffer, 0, buffer.size)
            if (read <= 0) break
            out.write(buffer, 0, read)
        }
        out.flush()
    }

    private fun copyStreamToPart(input: InputStream, part: SeekablePart) {
        val buffer = ByteArray(256 * 1024)
        var position = 0L
        part.setLength(0)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            part.seek(position)
            part.write(buffer, 0, read)
            position += read
        }
        part.sync()
    }

    override fun clearIdleDirectEntries(
        isActive: (Long) -> Boolean,
    ): CacheMaintenance.ClearOutcome {
        var deleted = 0
        var freed = 0L
        var skipped = 0
        val fileOutcome = CacheMaintenance.clearIdle(
            partsRoots = filePartsRoots(),
            torrentRoots = emptyList(),
            isActiveDownload = isActive,
            isActiveTorrent = { false },
        )
        deleted += fileOutcome.deletedDirs
        freed += fileOutcome.freedBytes
        skipped += fileOutcome.skippedActive
        safPartsDir(create = false)?.listEntries().orEmpty().forEach { entry ->
            val id = entry.takeIf { it.isDirectory }?.name?.toLongOrNull() ?: return@forEach
            if (isActive(id)) {
                skipped++
                return@forEach
            }
            val dir = safEntryDir(id, create = false) ?: return@forEach
            val size = safDirSize(dir)
            if (dir.delete()) {
                deleted++
                freed += size
            }
        }
        return CacheMaintenance.ClearOutcome(deleted, freed, skipped)
    }
}
