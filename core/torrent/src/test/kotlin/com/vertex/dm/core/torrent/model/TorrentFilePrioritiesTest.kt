package com.vertex.dm.core.torrent.model

import com.frostwire.jlibtorrent.Priority
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TorrentFilePrioritiesTest {

    @Test fun `defaults to NORMAL for unlisted files`() {
        val result = TorrentFilePriorities.toPriorityArray(emptyList(), 3)
        assertThat(result.toList()).containsExactly(Priority.NORMAL, Priority.NORMAL, Priority.NORMAL)
    }

    @Test fun `skip maps to IGNORE and high maps to SEVEN`() {
        val result = TorrentFilePriorities.toPriorityArray(
            listOf(
                TorrentFileSelection(0, TorrentFilePriority.SKIP),
                TorrentFileSelection(1, TorrentFilePriority.LOW),
                TorrentFileSelection(2, TorrentFilePriority.HIGH),
            ),
            3,
        )
        assertThat(result.toList()).containsExactly(Priority.IGNORE, Priority.TWO, Priority.SEVEN)
    }

    @Test fun `out of range selections are dropped`() {
        val result = TorrentFilePriorities.toPriorityArray(
            listOf(
                TorrentFileSelection(-1, TorrentFilePriority.SKIP),
                TorrentFileSelection(5, TorrentFilePriority.SKIP),
            ),
            2,
        )
        assertThat(result.toList()).containsExactly(Priority.NORMAL, Priority.NORMAL)
    }

    @Test fun `duplicate selections keep the last one`() {
        val result = TorrentFilePriorities.toPriorityArray(
            listOf(
                TorrentFileSelection(0, TorrentFilePriority.LOW),
                TorrentFileSelection(0, TorrentFilePriority.HIGH),
            ),
            1,
        )
        assertThat(result.toList()).containsExactly(Priority.SEVEN)
    }

    @Test fun `priority round trips through libtorrent values`() {
        TorrentFilePriority.entries.forEach { priority ->
            val roundTripped = TorrentFilePriorities.run {
                priority.toLibtorrent().toModel()
            }
            assertThat(roundTripped).isEqualTo(priority)
        }
    }

    @Test fun `zero files yields an empty array`() {
        assertThat(TorrentFilePriorities.toPriorityArray(emptyList(), 0)).isEmpty()
    }
}
