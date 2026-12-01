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
    fun `rejects unsupported schemes`() {
        assertThat(UrlValidator.normalize("ftp://example.com/file.zip")).isNull()
        assertThat(UrlValidator.normalize("file:///sdcard/x.txt")).isNull()
        assertThat(UrlValidator.normalize("javascript:alert(1)")).isNull()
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
            ftp://ignored.example.com/three.7z
        """.trimIndent()
        val urls = UrlValidator.extractUrls(text)
        assertThat(urls).containsExactly(
            "https://a.example.com/one.zip",
            "http://b.example.com/two.mp4",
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

    @Test fun `accepts magnet with base32 btih`() {
        val magnet = "magnet:?xt=urn:btih:MFRGGZDFMZTWQ2LKNNWG23TPOJQXE4A7&dn=Example"
        assertThat(UrlValidator.normalize(magnet)).isEqualTo(magnet)
    }

    @Test fun `accepts magnet with v2 btmh multihash`() {
        val magnet = "magnet:?xt=urn:btmh:1220${"11".repeat(32)}&dn=Example"
        assertThat(UrlValidator.normalize(magnet)).isEqualTo(magnet)
    }

    @Test fun `rejects magnet whose query is only in the fragment`() {
        assertThat(UrlValidator.normalize("magnet:#xt=urn:btih:0123456789abcdef0123456789abcdef01234567")).isNull()
    }

    @Test fun `percentDecode leaves plus alone and decodes percent escapes`() {
        assertThat(UrlValidator.percentDecode("a+b%20c%2Fd")).isEqualTo("a+b c/d")
        assertThat(UrlValidator.percentDecode("100%")).isEqualTo("100%")
        assertThat(UrlValidator.percentDecode("%D9%85%D9%88%D8%B2%DB%8C%DA%A9")).isEqualTo("موزیک")
    }

    @Test fun `rejects malformed magnet URI without btih`() {
        assertThat(UrlValidator.normalize("magnet:?dn=Example")).isNull()
    }

    @Test fun `extracts magnet links from shared text`() {
        val magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Example"
        assertThat(UrlValidator.extractUrls("Download this $magnet now")).containsExactly(magnet)
    }

}
