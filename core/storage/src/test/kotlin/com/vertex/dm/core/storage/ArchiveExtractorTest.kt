package com.vertex.dm.core.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * AUD-570 (file branch): the local-file path opens the archive with
 * ZipFile, which validates the central directory up front — a corrupt
 * archive fails loudly instead of reporting a silent zero-entry success,
 * and a valid archive extracts byte-exact.
 *
 * The SAF branch (saveTreeUri != null) needs a DocumentsProvider harness
 * and is not exercised here; its stream-close guarantee is covered by
 * code inspection only (the stream is closed by `use` even when magic
 * validation throws).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveExtractorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val extractor get() = ArchiveExtractor(context)

    private fun zipFile(name: String, entries: Map<String, ByteArray>): File {
        val file = File(tmp.root, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (entryName, bytes) ->
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test fun `valid zip extracts entries byte exact`() = runBlocking {
        val zip = zipFile("good.zip", mapOf("a.txt" to "hello".toByteArray(), "dir/b.txt" to "world!".toByteArray()))
        val result = extractor.extractZip("file://${zip.absolutePath}", null, "good.zip")
        assertThat(result.entries).isEqualTo(2)
        assertThat(result.bytes).isEqualTo(11L)
        val dest = File(result.destination)
        assertThat(File(dest, "a.txt").readText()).isEqualTo("hello")
        assertThat(File(dest, "dir/b.txt").readText()).isEqualTo("world!")
    }

    @Test fun `corrupt zip throws instead of reporting zero entry success`() = runBlocking {
        val bad = File(tmp.root, "bad.zip").apply { writeBytes(ByteArray(64) { it.toByte() }) }
        val thrown = runCatching {
            extractor.extractZip("file://${bad.absolutePath}", null, "bad.zip")
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(java.util.zip.ZipException::class.java)
    }

    @Test fun `truncated zip throws instead of extracting a prefix`() = runBlocking {
        val good = zipFile("full.zip", mapOf("a.txt" to "hello".toByteArray()))
        val truncated = File(tmp.root, "trunc.zip").apply {
            writeBytes(good.readBytes().copyOfRange(0, 10))
        }
        val thrown = runCatching {
            extractor.extractZip("file://${truncated.absolutePath}", null, "trunc.zip")
        }.exceptionOrNull()
        assertThat(thrown).isNotNull()
    }

    @Test fun `non zip file uri throws`() = runBlocking {
        val txt = File(tmp.root, "plain.txt").apply { writeText("not a zip") }
        val thrown = runCatching {
            extractor.extractZip("file://${txt.absolutePath}", null, "plain.txt")
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(java.util.zip.ZipException::class.java)
    }

    // --------------------------------------------------------------- SAF branch

    @After
    fun tearDownMocks() {
        unmockkAll()
    }

    /** Counts close() calls so a leak is observable instead of assumed. */
    private class CountingInputStream(private val delegate: InputStream) : InputStream() {
        var closed = false
        override fun read(): Int = delegate.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
        override fun close() {
            closed = true
            delegate.close()
        }
    }

    /**
     * AUD-582: the SAF branch opens the archive through the ContentResolver
     * and validates the ZIP magic before extracting. A non-ZIP stream must
     * still be closed (no descriptor leak) even though validation throws.
     *
     * The DocumentsProvider plumbing is mocked (mockkStatic on
     * DocumentFile.fromTreeUri); the stream-close guarantee under test is
     * the real `.use {}` in extractZip, fed by a real counting stream
     * registered with Robolectric's ContentResolver.
     */
    private fun mockSafTree(): DocumentFile {
        mockkStatic(DocumentFile::class)
        val tree = mockk<DocumentFile>()
        val dir = mockk<DocumentFile>()
        every { DocumentFile.fromTreeUri(any(), any()) } returns tree
        every { tree.findFile(any()) } returns null
        every { tree.createDirectory(any()) } returns dir
        return tree
    }

    @Test fun `saf stream closed on bad magic`() = runBlocking {
        mockSafTree()
        val sourceUri = Uri.parse("content://com.example.provider/source.zip")
        val counting = CountingInputStream(ByteArrayInputStream("not a zip".toByteArray()))
        shadowOf(context.contentResolver).registerInputStream(sourceUri, counting)
        val thrown = runCatching {
            extractor.extractZip(
                "content://com.example.provider/source.zip",
                "content://com.example.provider/tree/123",
                "source.zip",
            )
        }.exceptionOrNull()
        assertThat(thrown).isInstanceOf(java.util.zip.ZipException::class.java)
        assertThat(counting.closed).isTrue()
    }

    @Test fun `saf open failure throws instead of crashing`() = runBlocking {
        // AUD-598: the resolver cannot open the document — the extractor
        // must surface an exception, never a silent success or an NPE.
        // In Robolectric the unregistered read throws the shadow's
        // UnsupportedOperationException; on a device the same call site
        // throws FileNotFoundException (or returns null, which the
        // extractor turns into IllegalStateException "Cannot open ZIP").
        // What is pinned here is the failure surfacing, not the exact
        // exception type, which is resolver-dependent.
        mockSafTree()
        val thrown = runCatching {
            extractor.extractZip(
                "content://com.example.provider/missing.zip",
                "content://com.example.provider/tree/123",
                "missing.zip",
            )
        }.exceptionOrNull()
        assertThat(thrown).isNotNull()
        assertThat(thrown).isNotInstanceOf(NullPointerException::class.java)
    }
}
