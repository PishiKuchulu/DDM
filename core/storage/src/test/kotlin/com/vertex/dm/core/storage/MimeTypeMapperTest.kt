package com.vertex.dm.core.storage

import com.vertex.dm.core.common.DownloadCategory
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MimeTypeMapperTest {

    @Test
    fun `extension to category`() {
        assertThat(MimeTypeMapper.categoryForFileName("movie.mp4"))
            .isEqualTo(DownloadCategory.VIDEO)
        assertThat(MimeTypeMapper.categoryForFileName("song.MP3"))
            .isEqualTo(DownloadCategory.MUSIC)
        assertThat(MimeTypeMapper.categoryForFileName("photo.jpeg"))
            .isEqualTo(DownloadCategory.IMAGE)
        assertThat(MimeTypeMapper.categoryForFileName("app.apk"))
            .isEqualTo(DownloadCategory.APK)
        assertThat(MimeTypeMapper.categoryForFileName("pack.7z"))
            .isEqualTo(DownloadCategory.ARCHIVE)
        assertThat(MimeTypeMapper.categoryForFileName("doc.docx"))
            .isEqualTo(DownloadCategory.DOCUMENT)
        assertThat(MimeTypeMapper.categoryForFileName("unknown.zzz"))
            .isEqualTo(DownloadCategory.OTHER)
    }

    @Test
    fun `mime to category`() {
        assertThat(MimeTypeMapper.categoryForMime("video/webm"))
            .isEqualTo(DownloadCategory.VIDEO)
        assertThat(MimeTypeMapper.categoryForMime("audio/mpeg"))
            .isEqualTo(DownloadCategory.MUSIC)
        assertThat(MimeTypeMapper.categoryForMime("application/pdf"))
            .isEqualTo(DownloadCategory.DOCUMENT)
        assertThat(MimeTypeMapper.categoryForMime("application/vnd.android.package-archive"))
            .isEqualTo(DownloadCategory.APK)
        assertThat(MimeTypeMapper.categoryForMime("application/zip"))
            .isEqualTo(DownloadCategory.ARCHIVE)
    }

    @Test
    fun `extension wins over mime`() {
        val category = MimeTypeMapper.resolveCategory("file.bin", "video/mp4")
        assertThat(category).isEqualTo(DownloadCategory.OTHER)
    }

    @Test
    fun `mime fallback when no extension`() {
        val category = MimeTypeMapper.resolveCategory("no-extension", "image/png")
        assertThat(category).isEqualTo(DownloadCategory.IMAGE)
    }

    @Test
    fun `extension from mime`() {
        assertThat(MimeTypeMapper.extensionFromMime("application/zip")).isEqualTo("zip")
        assertThat(MimeTypeMapper.extensionFromMime("image/jpeg")).isEqualTo("jpg")
        assertThat(MimeTypeMapper.extensionFromMime("audio/mpeg")).isEqualTo("mp3")
        assertThat(MimeTypeMapper.extensionFromMime("bogus/type")).isNull()
    }

    @Test
    fun `mime for file name`() {
        assertThat(MimeTypeMapper.mimeForFileName("a.zip")).isEqualTo("application/zip")
        assertThat(MimeTypeMapper.mimeForFileName("noext")).isNull()
    }

    @Test
    fun `registered mime types are exact`() {
        // Regression guards: these were previously emitted wrong.
        assertThat(MimeTypeMapper.mimeForFileName("icon.svg")).isEqualTo("image/svg+xml")
        assertThat(MimeTypeMapper.mimeForFileName("pic.jpg")).isEqualTo("image/jpeg")
        assertThat(MimeTypeMapper.mimeForFileName("song.mp3")).isEqualTo("audio/mpeg")
        assertThat(MimeTypeMapper.mimeForFileName("pack.7z"))
            .isEqualTo("application/x-7z-compressed")
        assertThat(MimeTypeMapper.mimeForFileName("clip.mkv")).isEqualTo("video/x-matroska")
        assertThat(MimeTypeMapper.mimeForFileName("clip.mov")).isEqualTo("video/quicktime")
        assertThat(MimeTypeMapper.mimeForFileName("clip.avi")).isEqualTo("video/x-msvideo")
        assertThat(MimeTypeMapper.mimeForFileName("notes.txt")).isEqualTo("text/plain")
        assertThat(MimeTypeMapper.mimeForFileName("data.csv")).isEqualTo("text/csv")
        assertThat(MimeTypeMapper.mimeForFileName("arch.tar")).isEqualTo("application/x-tar")
        assertThat(MimeTypeMapper.mimeForFileName("arch.gz")).isEqualTo("application/gzip")
        assertThat(MimeTypeMapper.mimeForFileName("media.ts")).isEqualTo("video/mp2t")
    }

    @Test
    fun `reverse lookup for corrected mimes`() {
        assertThat(MimeTypeMapper.extensionFromMime("image/svg+xml")).isEqualTo("svg")
        assertThat(MimeTypeMapper.extensionFromMime("video/x-matroska")).isEqualTo("mkv")
        assertThat(MimeTypeMapper.extensionFromMime("application/x-7z-compressed")).isEqualTo("7z")
        assertThat(MimeTypeMapper.extensionFromMime("audio/x-ms-wma")).isEqualTo("wma")
    }
}
