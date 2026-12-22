package com.vertex.dm.core.common

import com.vertex.dm.core.common.util.UrlValidator
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UrlValidatorTest {

    @Test
    fun `normalizes bare host to https`() {
        assertThat(UrlValidator.normalize("example.com/file.zip"))
            .isEqualTo("https://example.com/file.zip")
    }

    @Test
    fun `keeps http scheme`() {
        assertThat(UrlValidator.normalize("http://example.com/a.zip"))
            .isEqualTo("http://example.com/a.zip")
    }

    @Test
    fun `rejects empty and blank input`() {
        assertThat(UrlValidator.normalize("")).isNull()
        assertThat(UrlValidator.normalize("   ")).isNull()
    }

    @Test
    fun `accepts ftp and ftps schemes while rejecting dangerous schemes`() {
        assertThat(UrlValidator.normalize("ftp://example.com/file.zip"))
            .isEqualTo("ftp://example.com/file.zip")
        assertThat(UrlValidator.normalize("ftps://example.com/file.zip"))
            .isEqualTo("ftps://example.com/file.zip")
        assertThat(UrlValidator.normalize("file:///sdcard/x.txt")).isNull()
        assertThat(UrlValidator.normalize("javascript:alert(1)")).isNull()
        assertThat(UrlValidator.normalize("content://provider/item")).isNull()
    }

    @Test
    fun `rejects missing host`() {
        assertThat(UrlValidator.normalize("https:///path/only")).isNull()
    }

    @Test
    fun `rejects garbage`() {
        assertThat(UrlValidator.normalize("not a url at all")).isNull()
        assertThat(UrlValidator.normalize("http://")).isNull()
    }

    @Test
    fun `extracts urls from free text and dedupes`() {
        val text = """
            Check these out:
            https://a.example.com/one.zip
            http://b.example.com/two.mp4,
            https://a.example.com/one.zip (duplicate)
            ftp://files.example.com/three.7z
        """.trimIndent()
        val urls = UrlValidator.extractUrls(text)
        assertThat(urls).containsExactly(
            "https://a.example.com/one.zip",
            "http://b.example.com/two.mp4",
            "ftp://files.example.com/three.7z",
        ).inOrder()
    }

    @Test
    fun `lastPathSegment returns file name`() {
        assertThat(UrlValidator.lastPathSegment("https://example.com/dir/video.mp4?raw=1"))
            .isEqualTo("video.mp4")
    }

    @Test
    fun `lastPathSegment null for trailing slash`() {
        assertThat(UrlValidator.lastPathSegment("https://example.com/dir/")).isNull()
    }
    @Test fun `accepts valid magnet URI`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Example"
        assertThat(UrlValidator.normalize(magnet)).isEqualTo(magnet)
    }

    @Test fun `rejects malformed magnet URI without btih`() {
        assertThat(UrlValidator.normalize("magnet:?dn=Example")).isNull()
    }

    @Test fun `extracts magnet links from shared text`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Example"
        assertThat(UrlValidator.extractUrls("Download this $magnet now")).containsExactly(magnet)
    }

    @Test fun `rejects magnet URI with invalid short btih`() {
        assertThat(UrlValidator.normalize("magnet:?xt=urn:btih:short")).isNull()
        assertThat(UrlValidator.normalize("magnet:?xt=urn:btmh:1220deadbeef")).isNull()
    }

    @Test fun `lastPathSegment percent decodes while preserving literal plus`() {
        assertThat(UrlValidator.lastPathSegment("https://example.com/C%2B%2B+Guide%20v2.pdf"))
            .isEqualTo("C+++Guide v2.pdf")
    }

}
