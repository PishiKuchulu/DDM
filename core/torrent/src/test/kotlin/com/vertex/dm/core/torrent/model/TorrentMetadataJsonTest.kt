package com.vertex.dm.core.torrent.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TorrentMetadataJsonTest {

    @Test fun `file list round trips`() {
        val files = listOf(
            TorrentFileDescriptor(0, "dir/a.bin", 100L),
            TorrentFileDescriptor(1, "b.bin", 0L),
        )
        val decoded = TorrentMetadataJson.filesFromJson(TorrentMetadataJson.filesToJson(files))
        assertThat(decoded).isEqualTo(files)
    }

    @Test fun `selections round trip`() {
        val selections = listOf(
            TorrentFileSelection(0, TorrentFilePriority.SKIP),
            TorrentFileSelection(2, TorrentFilePriority.HIGH),
        )
        val decoded = TorrentMetadataJson.selectionsFromJson(
            TorrentMetadataJson.selectionsToJson(selections),
        )
        assertThat(decoded).isEqualTo(selections)
    }

    @Test fun `trackers round trip`() {
        val trackers = listOf("udp://tracker.example.com:1337/announce", "https://example.com/announce")
        val decoded = TorrentMetadataJson.trackersFromJson(
            TorrentMetadataJson.trackersToJson(trackers),
        )
        assertThat(decoded).isEqualTo(trackers)
    }

    @Test fun `corrupt JSON decodes to empty lists, never throws`() {
        assertThat(TorrentMetadataJson.filesFromJson("not json")).isEmpty()
        assertThat(TorrentMetadataJson.selectionsFromJson("{bad")).isEmpty()
        assertThat(TorrentMetadataJson.trackersFromJson("")).isEmpty()
    }

    @Test fun `unknown priority names fall back to NORMAL`() {
        val json = """[{"i":0,"pr":"NOPE"}]"""
        assertThat(TorrentMetadataJson.selectionsFromJson(json))
            .containsExactly(TorrentFileSelection(0, TorrentFilePriority.NORMAL))
    }
}
