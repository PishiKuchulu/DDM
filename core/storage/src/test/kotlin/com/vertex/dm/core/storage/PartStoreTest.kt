package com.vertex.dm.core.storage

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.cache.CacheLocationSetting
import com.vertex.dm.core.common.cache.CacheLocationSource
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The SAF overlay for DIRECT downloads' chunk parts: a user-picked folder
 * holds parts as documents, torrent work and HLS/DASH segments never enter
 * it, and an unreachable folder falls back to plain files.
 *
 * The SAF tree is faked in memory; the DocumentFile/PFD path is covered by
 * [ChannelSeekablePartTest] (real channels) plus the engine tests, since a
 * ContentResolver cannot run in a plain JVM test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartStoreTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val folderUri = "content://com.android.externalstorage.documents/tree/primary%3AMyCache"

    private class MemorySeekablePart(private val file: MemorySafFile) : SeekablePart {
        private var position = 0L
        override fun length(): Long = file.data.size.toLong()
        override fun setLength(size: Long) {
            file.data = file.data.copyOf(size.toInt())
            if (position > size) position = size
        }
        override fun seek(position: Long) {
            require(position >= 0) { "Negative seek position: $position" }
            this.position = position
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val available = file.data.size.toLong() - position
            if (available <= 0) return -1
            val n = minOf(length.toLong(), available).toInt()
            file.data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            position += n
            return n
        }
        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            val end = position.toInt() + length
            if (end > file.data.size) file.data = file.data.copyOf(end)
            buffer.copyInto(file.data, position.toInt(), offset, offset + length)
            position += length
        }
        override fun sync() {}
        override fun close() {}
    }

    private class MemorySafFile(
        override val uriString: String,
        val name: String,
        var parent: MemorySafDir?,
    ) : SafFile {
        var data = ByteArray(0)
        override fun length(): Long = data.size.toLong()
        override fun delete(): Boolean {
            parent?.children?.remove(name)
            return true
        }
        override fun openPart(): SeekablePart = MemorySeekablePart(this)
    }

    private class MemorySafDir(
        val uriString: String,
        val name: String,
        var parent: MemorySafDir?,
    ) : SafTree {
        val children = LinkedHashMap<String, Any>()
        override fun findDir(name: String): SafTree? = children[name] as? MemorySafDir
        override fun createDir(name: String): SafTree? {
            findDir(name)?.let { return it }
            val dir = MemorySafDir("$uriString/$name", name, this)
            children[name] = dir
            return dir
        }
        override fun findFile(name: String): SafFile? = children[name] as? MemorySafFile
        override fun createFile(name: String, mimeType: String): SafFile? {
            (children[name] as? MemorySafFile)?.delete()
            val file = MemorySafFile("$uriString/$name", name, this)
            children[name] = file
            return file
        }
        override fun listEntries(): List<SafEntry> = children.map { (childName, child) ->
            SafEntry(
                childName,
                child is MemorySafDir,
                if (child is MemorySafFile) child.length() else 0L,
            )
        }
        override fun delete(): Boolean {
            parent?.children?.remove(name)
            return true
        }
    }

    private class MemorySafTreeAccessor : SafTreeAccessor {
        var root: MemorySafDir? = null
        fun addRoot(uri: String): MemorySafDir {
            val dir = MemorySafDir(uri, "", null)
            root = dir
            return dir
        }
        override fun rootTree(treeUriString: String): SafTree? =
            root?.takeIf { it.uriString == treeUriString }
        override fun document(uriString: String): SafFile? {
            val root = root ?: return null
            if (!uriString.startsWith(root.uriString + "/")) return null
            var current: Any = root
            for (segment in uriString.removePrefix(root.uriString + "/").split("/")) {
                current = (current as? MemorySafDir)?.children?.get(segment) ?: return null
            }
            return current as? MemorySafFile
        }
    }

    private fun fakeSource(partsRoot: File, folderUri: String?) =
        object : CacheLocationSource {
            override fun setting(): CacheLocationSetting =
                CacheLocationSetting(customFolderUri = folderUri)
            override fun cacheRoot(): File = partsRoot.parentFile!!
            override fun partsRoot(): File = partsRoot
            override fun torrentRoot(): File = File(partsRoot.parentFile, "torrents")
            override fun customFolderUri(): String? = folderUri
            override fun allPartsRoots(): List<File> = listOf(partsRoot)
            override fun allTorrentRoots(): List<File> =
                listOf(File(partsRoot.parentFile, "torrents"))
        }

    private fun store(
        partsRoot: File,
        folderUri: String?,
        accessor: SafTreeAccessor,
    ): PartStore = PartStores.create(context, fakeSource(partsRoot, folderUri), accessor)

    private fun tempRoot(prefix: String): File =
        File(context.cacheDir, prefix).apply { mkdirs() }

    private fun writeBytes(part: SeekablePart, bytes: ByteArray) {
        part.use { it.seek(0); it.write(bytes, 0, bytes.size); it.sync() }
    }

    private fun readAll(part: SeekablePart): ByteArray {
        part.use {
            it.seek(0)
            val out = ByteArray(it.length().toInt())
            var read = 0
            while (read < out.size) {
                val n = it.read(out, read, out.size - read)
                if (n <= 0) break
                read += n
            }
            return out.copyOf(read)
        }
    }

    @Test fun `fresh folder without parts dir counts as available`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("fresh"), folderUri, accessor)
        assertThat(parts.isSafFallbackActive()).isFalse()
        val locator = parts.newPartLocator(7L, 0)
        assertThat(locator.startsWith("content://")).isTrue()
        assertThat(parts.entryExists(7L)).isTrue()
    }

    @Test fun `SAF part round-trips seek read write truncate`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("roundtrip"), folderUri, accessor)
        val locator = parts.newPartLocator(11L, 0)
        writeBytes(parts.openPart(11L, 0, locator, create = true).part, "hello world".toByteArray())
        val part = parts.openPart(11L, 0, locator, create = false).part
        part.use {
            it.seek(6)
            val buf = ByteArray(5)
            assertThat(it.read(buf, 0, 5)).isEqualTo(5)
            assertThat(buf).isEqualTo("world".toByteArray())
            it.setLength(5)
            assertThat(it.length()).isEqualTo(5)
            it.seek(0)
            val head = ByteArray(5)
            assertThat(it.read(head, 0, 5)).isEqualTo(5)
            assertThat(head).isEqualTo("hello".toByteArray())
        }
    }

    @Test fun `missing SAF part is recreated empty on open with create`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("recreate"), folderUri, accessor)
        val locator = parts.newPartLocator(13L, 0)
        writeBytes(parts.openPart(13L, 0, locator, create = true).part, "data".toByteArray())
        parts.deletePart(locator)
        val reopened = parts.openPart(13L, 0, locator, create = true)
        assertThat(reopened.part.length()).isEqualTo(0)
        writeBytes(reopened.part, "again".toByteArray())
        assertThat(readAll(parts.openPart(13L, 0, reopened.locator, create = false).part))
            .isEqualTo("again".toByteArray())
    }

    @Test fun `unreachable folder falls back to plain files`() {
        val accessor = MemorySafTreeAccessor() // no root registered
        val root = tempRoot("fallback")
        val parts = store(root, folderUri, accessor)
        assertThat(parts.isSafFallbackActive()).isTrue()
        val locator = parts.newPartLocator(17L, 0)
        assertThat(locator.startsWith("content://")).isFalse()
        assertThat(File(locator).parentFile?.name).isEqualTo("17")
        writeBytes(parts.openPart(17L, 0, locator, create = true).part, "x".toByteArray())
        assertThat(parts.isLocatorReachable(locator)).isTrue()
    }

    @Test fun `no folder configured means no fallback and file locators`() {
        val parts = store(tempRoot("nofolder"), null, MemorySafTreeAccessor())
        assertThat(parts.isSafFallbackActive()).isFalse()
        val locator = parts.newPartLocator(19L, 0)
        assertThat(locator.startsWith("content://")).isFalse()
    }

    @Test fun `totalSizeBytes counts SAF parts`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("size"), folderUri, accessor)
        val locator = parts.newPartLocator(23L, 0)
        writeBytes(parts.openPart(23L, 0, locator, create = true).part, ByteArray(100) { 1 })
        assertThat(parts.totalSizeBytes()).isEqualTo(100)
    }

    @Test fun `migrate moves idle file entries into SAF and back`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val root = tempRoot("migrate")
        val fileStore = store(root, null, accessor)
        val fileLocator = fileStore.newPartLocator(29L, 0)
        writeBytes(fileStore.openPart(29L, 0, fileLocator, create = true).part, "payload".toByteArray())
        assertThat(File(fileLocator).exists()).isTrue()

        val safStore = store(root, folderUri, accessor)
        val movedIn = safStore.migrateIdleDirectEntries(
            isActive = { false },
            isDirect = { true },
            useSaf = true,
        )
        assertThat(movedIn.moved).isEqualTo(1)
        assertThat(movedIn.failed).isEmpty()
        assertThat(File(fileLocator).exists()).isFalse()
        assertThat(safStore.entryExists(29L)).isTrue()
        assertThat(safStore.listEntryIds()).containsExactly(29L)
        // Content survived the move: read it back through a fresh open by locator.
        val movedLocator = run {
            // Locators live under the entry dir; resolve via the accessor tree.
            val partsDir = accessor.root!!.findDir("parts")!!
            val entryDir = partsDir.findDir("29")!!
            entryDir.listEntries().single().let { entry ->
                "${(entryDir as MemorySafDir).uriString}/${entry.name}"
            }
        }
        assertThat(readAll(safStore.openPart(29L, 0, movedLocator, create = false).part))
            .isEqualTo("payload".toByteArray())

        // Move back while the folder is still known (the production order:
        // migrate first, clear the Uri after). The direction is explicit.
        val movedBack = safStore.migrateIdleDirectEntries(
            isActive = { false },
            isDirect = { true },
            useSaf = false,
        )
        assertThat(movedBack.moved).isEqualTo(1)
        assertThat(File(fileLocator).exists()).isTrue()
        assertThat(readAll(fileStore.openPart(29L, 0, fileLocator, create = false).part))
            .isEqualTo("payload".toByteArray())
    }

    @Test fun `migrate back finds nothing once the folder is already cleared`() {
        // Regression pin for the ordering rule: a store that no longer
        // knows the folder Uri cannot open its SAF dir, so a clear-first
        // order would strand the parts. The ViewModel must migrate first.
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val root = tempRoot("migrate-cleared-first")
        val safStore = store(root, folderUri, accessor)
        val locator = safStore.newPartLocator(41L, 0)
        writeBytes(safStore.openPart(41L, 0, locator, create = true).part, "stranded".toByteArray())
        val outcome = store(root, null, accessor).migrateIdleDirectEntries(
            isActive = { false },
            isDirect = { true },
            useSaf = false,
        )
        assertThat(outcome.moved).isEqualTo(0)
        assertThat(safStore.entryExists(41L)).isTrue()
    }

    @Test fun `migrate skips active entries`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val root = tempRoot("migrate-active")
        val fileStore = store(root, null, accessor)
        val locator = fileStore.newPartLocator(31L, 0)
        writeBytes(fileStore.openPart(31L, 0, locator, create = true).part, "keep".toByteArray())
        val outcome = store(root, folderUri, accessor).migrateIdleDirectEntries(
            isActive = { it == 31L },
            isDirect = { true },
            useSaf = true,
        )
        assertThat(outcome.moved).isEqualTo(0)
        assertThat(outcome.skippedActive).isEqualTo(1)
        assertThat(File(locator).exists()).isTrue()
    }

    @Test fun `migrate skips non-direct entries`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val root = tempRoot("migrate-nondirect")
        val fileStore = store(root, null, accessor)
        val locator = fileStore.newPartLocator(37L, 0)
        writeBytes(fileStore.openPart(37L, 0, locator, create = true).part, "media".toByteArray())
        val outcome = store(root, folderUri, accessor).migrateIdleDirectEntries(
            isActive = { false },
            isDirect = { false },
            useSaf = true,
        )
        assertThat(outcome.moved).isEqualTo(0)
        assertThat(File(locator).exists()).isTrue()
    }

    @Test fun `clearIdle deletes SAF idle entries and keeps active ones`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("clear"), folderUri, accessor)
        val idle = parts.newPartLocator(41L, 0)
        val busy = parts.newPartLocator(43L, 0)
        writeBytes(parts.openPart(41L, 0, idle, create = true).part, ByteArray(10) { 1 })
        writeBytes(parts.openPart(43L, 0, busy, create = true).part, ByteArray(20) { 2 })
        val outcome = parts.clearIdleDirectEntries(isActive = { it == 43L })
        assertThat(outcome.deletedDirs).isEqualTo(1)
        assertThat(outcome.freedBytes).isEqualTo(10)
        assertThat(outcome.skippedActive).isEqualTo(1)
        assertThat(parts.entryExists(41L)).isFalse()
        assertThat(parts.entryExists(43L)).isTrue()
        assertThat(parts.totalSizeBytes()).isEqualTo(20)
    }

    @Test fun `listEntryIds and entryExists span both stores`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val root = tempRoot("span")
        val fileStore = store(root, null, accessor)
        fileStore.newPartLocator(47L, 0)
        val safStore = store(root, folderUri, accessor)
        safStore.newPartLocator(53L, 0)
        assertThat(safStore.listEntryIds()).containsExactly(47L, 53L)
        assertThat(safStore.entryExists(47L)).isTrue()
        assertThat(safStore.entryExists(53L)).isTrue()
        assertThat(safStore.entryExists(59L)).isFalse()
        safStore.deleteEntry(53L)
        assertThat(safStore.listEntryIds()).containsExactly(47L)
    }

    @Test fun `assembly reads a SAF part sequentially`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("assembly"), folderUri, accessor)
        val locator = parts.newPartLocator(61L, 0)
        writeBytes(parts.openPart(61L, 0, locator, create = true).part, "assembled".toByteArray())
        val bytes = parts.openPartInput(locator).use { it.readBytes() }
        assertThat(bytes).isEqualTo("assembled".toByteArray())
    }

    @Test fun `unreachable SAF locator is not reachable`() {
        val accessor = MemorySafTreeAccessor().apply { addRoot(folderUri) }
        val parts = store(tempRoot("unreach"), folderUri, accessor)
        val locator = parts.newPartLocator(67L, 0)
        assertThat(parts.isLocatorReachable(locator)).isTrue()
        // Revoke the folder: the same locator is now unreachable.
        accessor.root = null
        assertThat(parts.isLocatorReachable(locator)).isFalse()
        assertThat(parts.isSafFallbackActive()).isTrue()
    }
}
