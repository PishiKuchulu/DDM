package com.vertex.dm.core.torrent.engine

import com.google.common.truth.Truth.assertThat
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
}
