package com.vertex.dm.core.storage

import com.vertex.dm.core.common.cache.CacheMaintenance
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Random-access read/write over one chunk part file, wherever it lives.
 * Mirrors the `RandomAccessFile` subset the engine relies on, so a part in a
 * user-picked SAF folder behaves exactly like one on a plain filesystem path.
 */
interface SeekablePart : Closeable {
    fun length(): Long
    fun setLength(size: Long)
    fun seek(position: Long)
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun write(buffer: ByteArray, offset: Int, length: Int)
    fun sync()
}

/**
 * [SeekablePart] over two NIO channels sharing one open file description.
 * All I/O is positional, so the shared file offset never matters. The read
 * channel must be readable, the write channel writable; for a
 * `RandomAccessFile` channel both are the same object.
 */
class ChannelSeekablePart(
    private val readChannel: FileChannel,
    private val writeChannel: FileChannel,
    private val onClose: () -> Unit = {},
) : SeekablePart {
    private var position = 0L

    override fun length(): Long = readChannel.size()

    override fun setLength(size: Long) {
        writeChannel.truncate(size)
        if (position > size) position = size
    }

    override fun seek(position: Long) {
        require(position >= 0) { "Negative seek position: $position" }
        this.position = position
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val buf = ByteBuffer.wrap(buffer, offset, length)
        var total = 0
        while (buf.hasRemaining()) {
            val n = readChannel.read(buf, position + total)
            if (n < 0) return if (total == 0) -1 else total
            if (n == 0) break
            total += n
        }
        position += total
        return total
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        val buf = ByteBuffer.wrap(buffer, offset, length)
        var total = 0
        while (buf.hasRemaining()) {
            val n = writeChannel.write(buf, position + total)
            if (n <= 0) throw IOException("Short write on part file")
            total += n
        }
        position += total
    }

    override fun sync() {
        writeChannel.force(true)
    }

    override fun close() {
        runCatching { readChannel.close() }
        runCatching { writeChannel.close() }
        runCatching { onClose() }
    }
}

/** Sequential read over a [SeekablePart], for assembly. */
internal class SeekablePartInputStream(
    private val part: SeekablePart,
) : InputStream() {
    override fun read(): Int {
        val buf = ByteArray(1)
        return if (read(buf, 0, 1) <= 0) -1 else buf[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = part.read(b, off, len)

    override fun close() {
        part.close()
    }
}

/**
 * Where DIRECT downloads' chunk part files live, and how to reach them.
 *
 * A part is identified by a locator string persisted in the chunk row: an
 * absolute filesystem path for File-backed parts, a `content://` document
 * Uri for parts in a user-picked SAF folder. The locator, not the caller's
 * guess, decides which backing store answers — so a download started before
 * a location switch keeps working where its parts actually are.
 */
/** Part file naming, shared by the chunk planner, the engine and the stores. */
object PartFileNames {
    fun fileNameFor(downloadId: Long, chunkIndex: Int): String =
        "d${downloadId}_c$chunkIndex.part"
}

interface PartStore {
    /** An opened part plus the locator it is actually stored under (a recreated SAF document gets a new Uri). */
    data class OpenedPart(val part: SeekablePart, val locator: String)

    /** Creates the empty part for a NEW chunk in the current direct store. */
    fun newPartLocator(downloadId: Long, chunkIndex: Int): String

    /**
     * Opens a part for random access; creates it when [create] and missing.
     * A recreated SAF document reports its new locator — callers persist it.
     */
    fun openPart(downloadId: Long, chunkIndex: Int, locator: String, create: Boolean): OpenedPart

    /** Opens a part when the caller does not know its id/index (no recreation). */
    fun openPart(locator: String, create: Boolean): SeekablePart =
        openPart(0L, 0, locator, create).part

    /** Sequential read of a part, for assembly. */
    fun openPartInput(locator: String): InputStream

    /** Deletes one part file. Missing parts are a no-op. */
    fun deletePart(locator: String)

    /** Deletes a whole per-download entry (all its parts) from every store. */
    fun deleteEntry(downloadId: Long)

    /** True when any store holds an entry dir for this download. */
    fun entryExists(downloadId: Long): Boolean

    /** Numeric entry ids present in any store (File roots + SAF folder). */
    fun listEntryIds(): List<Long>

    /** Bytes held by DIRECT parts across all stores. */
    fun totalSizeBytes(): Long

    /** True when a part locator can be opened right now (no missing volume, no revoked permission). */
    fun isLocatorReachable(locator: String): Boolean

    /** True when a SAF folder is configured but currently unreachable: new parts fall back to internal storage. */
    fun isSafFallbackActive(): Boolean

    /**
     * Moves idle DIRECT entries from every non-current store into the
     * current direct store. Active entries and non-DIRECT entries are
     * skipped; a failed move leaves the entry in place and is reported.
     *
     * The direction is an explicit caller decision, not inferred from the
     * current setting: clearing a folder must move SAF entries back to
     * files *before* the folder Uri is cleared, when the SAF dir can
     * still be opened; inferring from the setting would find nothing.
     *
     * @param useSaf true moves file entries into the SAF folder (the
     *   folder must be usable); false moves SAF entries back to files.
     */
    fun migrateIdleDirectEntries(
        isActive: (Long) -> Boolean,
        isDirect: (Long) -> Boolean,
        useSaf: Boolean,
    ): CacheMaintenance.MoveOutcome

    /** Deletes idle DIRECT entries from every store. */
    fun clearIdleDirectEntries(
        isActive: (Long) -> Boolean,
    ): CacheMaintenance.ClearOutcome
}
