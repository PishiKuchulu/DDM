package com.vertex.dm.core.storage

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Phase B2 security verification: extraction must never escape the selected
 * destination, resource limits must be enforced, and malformed archives must
 * fail safely instead of producing partial/corrupt output silently.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveExtractorSecurityTest {

    private lateinit var extractor: ArchiveExtractor
    private lateinit var workDir: File

    @Before
    fun setUp() {
        extractor = ArchiveExtractor(ApplicationProvider.getApplicationContext<Application>())
        workDir = createTempDirectory(prefix = "vertex-zip")
    }

    private fun zip(entries: List<Pair<String, String>>): File {
        val f = File(workDir, "test.zip")
        ZipOutputStream(FileOutputStream(f)).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return f
    }

    private fun uri(f: File): String = Uri.fromFile(f).toString()

    // ------------------------------------------------------------ happy path

    @Test fun `valid zip with files and nested directories extracts in place`() = runTest {
        val src = zip(
            listOf(
                "a.txt" to "A",
                "dir/b.txt" to "B",
                "dir/sub/c.txt" to "C",
            ),
        )
        val result = extractor.extractZip(uri(src), null, "test.zip")

        assertEquals(3, result.entries)
        assertEquals(3L, result.bytes)
        val dest = File(result.destination)
        assertTrue(File(dest, "a.txt").readText() == "A")
        assertTrue(File(dest, "dir/b.txt").readText() == "B")
        assertTrue(File(dest, "dir/sub/c.txt").readText() == "C")
        // Destination is a sibling of the archive, inside the work dir.
        assertTrue(dest.parentFile == src.parentFile)
    }

    @Test fun `duplicate entry names do not abort extraction`() = runTest {
        // "dup.txt" and "./dup.txt" are distinct central-directory entries that
        // resolve to the same destination file (last write wins).
        val src = zip(listOf("dup.txt" to "first", "./dup.txt" to "second"))
        val result = extractor.extractZip(uri(src), null, "test.zip")
        assertEquals(2, result.entries)
        val dest = File(result.destination)
        assertTrue(File(dest, "dup.txt").exists())
    }

    @Test fun `backslash separators are normalized to nested directories`() = runTest {
        val src = zip(listOf("dir\\file.txt" to "X"))
        val result = extractor.extractZip(uri(src), null, "test.zip")
        assertTrue(File(File(result.destination), "dir/file.txt").readText() == "X")
    }

    // --------------------------------------------------------- traversal etc.

    @Test fun `dot dot traversal is rejected`() = runTest {
        val src = zip(listOf("../escape.txt" to "evil"))
        try {
            extractor.extractZip(uri(src), null, "test.zip")
            fail("Traversal must be rejected")
        } catch (e: SecurityException) {
            assertTrue(e.message!!.contains("Unsafe archive path"))
        }
        assertFalse(File(workDir, "escape.txt").exists())
        assertFalse(File(workDir.parentFile, "escape.txt").exists())
    }

    @Test fun `absolute path entries are rejected`() = runTest {
        val src = zip(listOf("/etc/passwd" to "evil"))
        try {
            extractor.extractZip(uri(src), null, "test.zip")
            fail("Absolute path must be rejected")
        } catch (e: SecurityException) {
            assertTrue(e.message!!.contains("Unsafe archive path"))
        }
    }

    @Test fun `canonical path escape is rejected`() = runTest {
        // "safe/../../escape" passes the naive ..-component scan only when
        // separators are normalized; canonical containment is the last line
        // of defense and must hold regardless.
        val src = zip(listOf("safe/../../escape.txt" to "evil"))
        try {
            extractor.extractZip(uri(src), null, "test.zip")
            fail("Canonical escape must be rejected")
        } catch (e: SecurityException) {
            // Rejected either by the component scan or the canonical check.
        }
        assertFalse(File(workDir, "escape.txt").exists())
    }

    @Test fun `nested dot dot inside directory names is rejected`() = runTest {
        val src = zip(listOf("a/../../evil.txt" to "evil"))
        try {
            extractor.extractZip(uri(src), null, "test.zip")
            fail("Nested traversal must be rejected")
        } catch (e: SecurityException) {
            // expected
        }
        assertFalse(File(workDir, "evil.txt").exists())
    }

    // -------------------------------------------------------- resource limits

    @Test fun `archive exceeding max entries is rejected`() = runTest {
        val f = File(workDir, "many.zip")
        ZipOutputStream(FileOutputStream(f)).use { zip ->
            repeat(ArchiveExtractor.MAX_ENTRIES + 1) { i ->
                zip.putNextEntry(ZipEntry("f$i.txt"))
                zip.write("x".toByteArray())
                zip.closeEntry()
            }
        }
        try {
            extractor.extractZip(uri(f), null, "many.zip")
            fail("Entry-count limit must be enforced")
        } catch (e: SecurityException) {
            assertTrue(e.message!!.contains("too many entries"))
        }
    }

    @Test fun `corrupted zip fails safely`() = runTest {
        val f = File(workDir, "corrupt.zip")
        f.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04) + "garbage-not-a-zip".toByteArray())
        try {
            extractor.extractZip(uri(f), null, "corrupt.zip")
            fail("Corrupt archive must fail")
        } catch (e: Exception) {
            // ZipException / IOException — any exception type is fine as long
            // as it is NOT a silent success.
        }
    }

    @Test fun `empty zip extracts zero entries without error`() = runTest {
        val src = zip(emptyList())
        val result = extractor.extractZip(uri(src), null, "empty.zip")
        assertEquals(0, result.entries)
    }

    @Test fun `unique destination directory is created per archive`() = runTest {
        val src1 = zip(listOf("a.txt" to "1"))
        val src2 = zip(listOf("a.txt" to "2"))
        val r1 = extractor.extractZip(uri(src1), null, "same.zip")
        val r2 = extractor.extractZip(uri(src2), null, "same.zip")
        assertFalse("second extraction must not overwrite the first", r1.destination == r2.destination)
    }

    @Test fun `windows drive letter entries are rejected consistently`() {
        listOf("C:\\Windows\\win.ini", "C:/Temp/evil.txt", "d:secret.txt").forEach { raw ->
            try {
                ArchiveExtractor.validateEntryPath(raw)
                fail("Drive-qualified path must be rejected: $raw")
            } catch (e: SecurityException) {
                assertTrue(e.message!!.contains("Unsafe archive path"))
            }
        }
    }

    @Test fun `benign root dot directory entry is tolerated`() = runTest {
        val f = File(workDir, "root-dot.zip")
        ZipOutputStream(FileOutputStream(f)).use { zip ->
            zip.putNextEntry(ZipEntry("./"))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("hello.txt"))
            zip.write("hi".toByteArray())
            zip.closeEntry()
        }
        val result = extractor.extractZip(uri(f), null, "root-dot.zip")
        assertTrue(File(File(result.destination), "hello.txt").readText() == "hi")
    }

    @Test fun `high compression ratio zip bomb is rejected`() = runTest {
        val f = File(workDir, "bomb.zip")
        ZipOutputStream(FileOutputStream(f)).use { zip ->
            zip.putNextEntry(ZipEntry("zeros.bin"))
            val chunk = ByteArray(64 * 1024)
            // 4 MiB of zeros compresses to ~4 KiB (> 100:1 ratio)
            repeat(64) { zip.write(chunk) }
            zip.closeEntry()
        }
        try {
            extractor.extractZip(uri(f), null, "bomb.zip")
            fail("Compression-ratio zip bomb must be rejected")
        } catch (e: SecurityException) {
            assertTrue(e.message!!.contains("compression ratio"))
        }
    }
}

private fun createTempDirectory(prefix: String): File =
    java.nio.file.Files.createTempDirectory(prefix).toFile()
