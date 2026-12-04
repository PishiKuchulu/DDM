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

    @Test fun `accepts http https and udp tracker URLs`() {
        listOf(
            "http://tracker.example.com/announce",
            "https://tracker.example.com:8080/announce",
            "udp://tracker.example.com:1337/announce",
        ).forEach {
            assertThat(TorrentValidation.validateTrackerUrl(it).isSuccess).isTrue()
        }
    }

    @Test fun `rejects tracker URLs without a usable scheme host or port`() {
        listOf(
            "",
            "tracker.example.com/announce",
            "ftp://tracker.example.com/announce",
            "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567",
            "udp://tracker.example.com/announce",
            "udp://tracker.example.com:0/announce",
            "http://tracker.example.com:8080/a b",
            "http:///announce",
        ).forEach {
            assertThat(TorrentValidation.validateTrackerUrl(it).isFailure).isTrue()
        }
    }

    @Test fun `rejects oversized tracker URLs`() {
        val url = "https://tracker.example.com/" + "a".repeat(2_048)
        assertThat(TorrentValidation.validateTrackerUrl(url).isFailure).isTrue()
    }

    @Test fun `seed limits accept zero as unlimited and reject negatives`() {
        assertThat(TorrentValidation.validateSeedRatio(0f).isSuccess).isTrue()
        assertThat(TorrentValidation.validateSeedRatio(2.5f).isSuccess).isTrue()
        assertThat(TorrentValidation.validateSeedRatio(-1f).isFailure).isTrue()
        assertThat(TorrentValidation.validateSeedRatio(Float.NaN).isFailure).isTrue()
        assertThat(TorrentValidation.validateSeedTimeMinutes(0L).isSuccess).isTrue()
        assertThat(TorrentValidation.validateSeedTimeMinutes(60L).isSuccess).isTrue()
        assertThat(TorrentValidation.validateSeedTimeMinutes(-1L).isFailure).isTrue()
    }

}
