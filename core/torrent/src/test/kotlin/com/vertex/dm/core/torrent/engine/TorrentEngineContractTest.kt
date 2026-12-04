package com.vertex.dm.core.torrent.engine

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.torrent.model.SeedConfig
import org.junit.Test

class TorrentEngineContractTest {
    @Test fun `magnet source preserves URI`() {
        val source = TorrentEngine.Source.Magnet("magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567")
        assertThat(source.uri).startsWith("magnet:")
    }

    @Test fun `local torrent source preserves content URI`() {
        val source = TorrentEngine.Source.LocalTorrent("content://com.example.provider/torrent/1")
        assertThat(source.uri).startsWith("content://")
    }

    @Test fun `seed config defaults to unlimited limits`() {
        val config = SeedConfig(enabled = false)
        assertThat(config.ratioLimit).isEqualTo(0f)
        assertThat(config.timeLimitMinutes).isEqualTo(0L)
    }

    @Test fun `snapshot defaults carry no metadata or file progress`() {
        val snapshot = TorrentEngine.Snapshot(
            downloadId = 1L,
            downloadedBytes = 0L,
            totalBytes = 0L,
            downloadRateBps = 0L,
            uploadRateBps = 0L,
            peers = 0,
            progress = 0f,
            finished = false,
            paused = false,
        )
        assertThat(snapshot.metadata).isNull()
        assertThat(snapshot.files).isEmpty()
        assertThat(snapshot.uploadedBytes).isEqualTo(0L)
    }
}
