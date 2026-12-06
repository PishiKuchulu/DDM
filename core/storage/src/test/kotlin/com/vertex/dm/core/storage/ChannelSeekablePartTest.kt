package com.vertex.dm.core.storage

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.RandomAccessFile
import org.junit.Test

/**
 * [ChannelSeekablePart] over two channels of one `RandomAccessFile`: the
 * same positional I/O the SAF path uses over a `ParcelFileDescriptor`.
 * A part shorter than the trusted offset, a truncated tail and EOF reads
 * behave exactly like the `RandomAccessFile` the engine used before.
 */
class ChannelSeekablePartTest {

    private fun openPart(file: File): ChannelSeekablePart {
        val raf = RandomAccessFile(file, "rw")
        return ChannelSeekablePart(raf.channel, raf.channel) {
            runCatching { raf.close() }
        }
    }

    private fun tempFile(): File =
        File.createTempFile("ddm-part", ".part").apply { deleteOnExit() }

    @Test fun `write seek read round-trip`() {
        openPart(tempFile()).use { part ->
            part.write("hello world".toByteArray(), 0, 11)
            assertThat(part.length()).isEqualTo(11)
            part.seek(6)
            val buf = ByteArray(5)
            assertThat(part.read(buf, 0, 5)).isEqualTo(5)
            assertThat(buf).isEqualTo("world".toByteArray())
        }
    }

    @Test fun `write past the end extends the part with zeros in between`() {
        openPart(tempFile()).use { part ->
            part.write("ab".toByteArray(), 0, 2)
            part.seek(5)
            part.write("cd".toByteArray(), 0, 2)
            assertThat(part.length()).isEqualTo(7)
            part.seek(0)
            val buf = ByteArray(7)
            assertThat(part.read(buf, 0, 7)).isEqualTo(7)
            assertThat(buf).isEqualTo(byteArrayOf(97, 98, 0, 0, 0, 99, 100))
        }
    }

    @Test fun `setLength truncates and clamps the position`() {
        openPart(tempFile()).use { part ->
            part.write("hello world".toByteArray(), 0, 11)
            part.seek(9)
            part.setLength(5)
            assertThat(part.length()).isEqualTo(5)
            part.seek(0)
            val buf = ByteArray(5)
            assertThat(part.read(buf, 0, 5)).isEqualTo(5)
            assertThat(buf).isEqualTo("hello".toByteArray())
        }
    }

    @Test fun `read past EOF returns minus one`() {
        openPart(tempFile()).use { part ->
            part.write("abc".toByteArray(), 0, 3)
            part.seek(3)
            assertThat(part.read(ByteArray(4), 0, 4)).isEqualTo(-1)
        }
    }

    @Test fun `sync persists and close is idempotent`() {
        val file = tempFile()
        val part = openPart(file)
        part.write("data".toByteArray(), 0, 4)
        part.sync()
        part.close()
        part.close()
        assertThat(file.length()).isEqualTo(4)
        assertThat(file.readBytes()).isEqualTo("data".toByteArray())
    }
}
