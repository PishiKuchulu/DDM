package com.vertex.dm.core.torrent.validation

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TorrentValidationTest {
    @Test fun `accepts lowercase hexadecimal btih`() {
        val result = TorrentValidation.parseMagnet(
            "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567&dn=Example"
        )
        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow().infoHashV1).isEqualTo("0123456789abcdef0123456789abcdef01234567")
        assertThat(result.getOrThrow().displayName).isEqualTo("Example")
    }

    @Test fun `accepts base32 btih`() {
        val result = TorrentValidation.parseMagnet(
            "magnet:?xt=urn:btih:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        )
        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow().infoHashV1).isEqualTo("0000000000000000000000000000000000000000")
    }

    @Test fun `accepts v2 btmh multihash`() {
        val hash = "11".repeat(32)
        val result = TorrentValidation.parseMagnet("magnet:?xt=urn:btmh:1220$hash")
        assertThat(result.isSuccess).isTrue()
        assertThat(result.getOrThrow().infoHashV2).isEqualTo(hash)
    }

    @Test fun `rejects magnet without supported info hash`() {
        assertThat(TorrentValidation.parseMagnet("magnet:?dn=missing-hash").isFailure).isTrue()
    }

    @Test fun `rejects oversized magnet`() {
        assertThat(TorrentValidation.parseMagnet("magnet:?xt=urn:btih:" + "a".repeat(20_000)).isFailure).isTrue()
    }

    @Test fun `rejects traversal and absolute torrent paths`() {
        listOf("../escape.txt", "/absolute.txt", "\\absolute.txt", "C:\\escape.txt", "dir/../escape.txt").forEach {
            assertThat(TorrentValidation.validateTorrentPath(it).isFailure).isTrue()
        }
    }

    @Test fun `accepts normal relative torrent path`() {
        assertThat(TorrentValidation.validateTorrentPath("folder/subfolder/file.bin").isSuccess).isTrue()
    }

    @Test fun `enforces metadata size and file count limits`() {
        assertThat(TorrentValidation.validateTorrentSize(0).isFailure).isTrue()
        assertThat(TorrentValidation.validateTorrentSize(TorrentValidation.MAX_TORRENT_FILE_BYTES).isSuccess).isTrue()
        assertThat(TorrentValidation.validateTorrentSize(TorrentValidation.MAX_TORRENT_FILE_BYTES + 1).isFailure).isTrue()
        assertThat(TorrentValidation.validateFileCount(TorrentValidation.MAX_FILES).isSuccess).isTrue()
        assertThat(TorrentValidation.validateFileCount(TorrentValidation.MAX_FILES + 1).isFailure).isTrue()
    }
    @Test fun `accepts mixed case btih and btmh prefixes`() {
        val v1 = TorrentValidation.parseMagnet("magnet:?xt=urn:BTIH:0123456789abcdef0123456789abcdef01234567")
        val hash = "11".repeat(32)
        val v2 = TorrentValidation.parseMagnet("magnet:?xt=urn:BtMh:1220$hash")
        assertThat(v1.isSuccess).isTrue()
        assertThat(v2.isSuccess).isTrue()
    }

    @Test fun `readBounded rejects streams exceeding byte cap`() {
        val withinLimit = TorrentValidation.readBounded(ByteArray(32) { 1 }.inputStream(), maxBytes = 64)
        assertThat(withinLimit.size).isEqualTo(32)

        val oversized = runCatching {
            TorrentValidation.readBounded(ByteArray(65) { 1 }.inputStream(), maxBytes = 64)
        }
        assertThat(oversized.isFailure).isTrue()
    }

}
