package com.vertex.dm.core.storage

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FileNameParserTest {

    @Test
    fun `user input wins over other hints`() {
        val name = FileNameParser.resolve(
            userInput = "my report.pdf",
            contentDispositionName = "server.pdf",
            urlSegment = "bin123",
            mimeType = "application/pdf",
        )
        assertThat(name).isEqualTo("my report.pdf")
    }

    @Test
    fun `content disposition beats url segment`() {
        val name = FileNameParser.resolve(
            userInput = null,
            contentDispositionName = "lecture 01.mp4",
            urlSegment = "a1b2c3",
            mimeType = "video/mp4",
        )
        assertThat(name).isEqualTo("lecture 01.mp4")
    }

    @Test
    fun `extension inferred from mime when missing`() {
        val name = FileNameParser.resolve(
            userInput = null,
            contentDispositionName = null,
            urlSegment = "latest-release",
            mimeType = "application/zip",
        )
        assertThat(name).isEqualTo("latest-release.zip")
    }

    @Test
    fun `sanitizes invalid filesystem characters`() {
        assertThat(FileNameParser.sanitize("bad:name*?.zip"))
            .isEqualTo("bad_name__.zip")
    }

    @Test
    fun `keeps persian filenames intact`() {
        val name = FileNameParser.sanitize("کتاب آموزشی.pdf")
        assertThat(name).isEqualTo("کتاب آموزشی.pdf")
    }

    @Test
    fun `collapses whitespace and trims trailing dots`() {
        assertThat(FileNameParser.sanitize("  a   b  .zip.. ")).isEqualTo("a b .zip")
    }

    @Test
    fun `blank becomes fallback with extension`() {
        val name = FileNameParser.sanitize("  ...  ", "application/pdf")
        assertThat(name).isEqualTo("download.pdf")
    }

    @Test
    fun `dedupe appends counter before extension`() {
        val existing = setOf("video.mp4", "video (1).mp4")
        assertThat(FileNameParser.dedupe("video.mp4", existing)).isEqualTo("video (2).mp4")
    }

    @Test
    fun `dedupe no-op when unique`() {
        assertThat(FileNameParser.dedupe("other.mkv", setOf("video.mp4"))).isEqualTo("other.mkv")
    }

    @Test
    fun `reserved windows names get underscore prefix`() {
        assertThat(FileNameParser.sanitize("CON")).isEqualTo("_CON")
        assertThat(FileNameParser.sanitize("CON.txt")).isEqualTo("_CON.txt")
        assertThat(FileNameParser.sanitize("NUL.zip")).isEqualTo("_NUL.zip")
        assertThat(FileNameParser.sanitize("LPT1.bin")).isEqualTo("_LPT1.bin")
    }

    @Test
    fun `path traversal segments are neutralized`() {
        val name = FileNameParser.sanitize("../../etc/passwd")
        // No separators survive and the name never starts with a dot,
        // so it can only ever be a single harmless file name.
        assertThat(name).doesNotContain("/")
        assertThat(name).doesNotContain("\\")
        assertThat(name).doesNotMatch("^\\..*")
    }

    @Test
    fun `sanitize appends extension inferred from mime`() {
        // Regression guard: the ensureExtension result used to be discarded.
        assertThat(FileNameParser.sanitize("archive-data", "application/zip"))
            .isEqualTo("archive-data.zip")
    }

    @Test
    fun `truncation keeps a usable extension`() {
        val longBase = "x".repeat(300)
        val name = FileNameParser.sanitize("$longBase.tar.gz")
        assertThat(name.length).isAtMost(180)
        assertThat(name).endsWith(".gz")
        assertThat(name).startsWith("xxx")
    }

    @Test
    fun `control characters are replaced`() {
        val name = FileNameParser.sanitize("bad\u0000name\u001F.zip")
        assertThat(name).isEqualTo("bad_name_.zip")
    }

    @Test
    fun `unicode bidi override characters are stripped`() {
        val spoofed = "report_\u202Efdp.apk"
        val cleaned = FileNameParser.sanitize(spoofed)
        assertThat(cleaned).doesNotContain("\u202E")
        assertThat(cleaned).endsWith(".apk")
    }

    @Test
    fun `deceptive double executable extensions are neutralized`() {
        val cleaned = FileNameParser.sanitize("invoice.pdf.apk")
        assertThat(cleaned).isEqualTo("invoice_pdf.apk")
        assertThat(FileNameParser.isExecutableOrScript(cleaned)).isTrue()
        assertThat(FileNameParser.isExecutableOrScript("notes.pdf")).isFalse()
    }
}
