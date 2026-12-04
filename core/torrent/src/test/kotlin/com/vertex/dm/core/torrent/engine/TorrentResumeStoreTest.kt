package com.vertex.dm.core.torrent.engine

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TorrentResumeStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val store = TorrentResumeStore()

    @Test fun `save then load round trips bytes`() {
        val dir = temp.newFolder("torrent-1")
        val data = byteArrayOf(1, 2, 3, 4, 5)
        assertThat(store.save(dir, data)).isTrue()
        assertThat(store.load(dir)).isEqualTo(data)
    }

    @Test fun `missing file loads as null`() {
        assertThat(store.load(temp.newFolder("torrent-2"))).isNull()
    }

    @Test fun `empty data is refused and loads as null`() {
        val dir = temp.newFolder("torrent-3")
        assertThat(store.save(dir, ByteArray(0))).isFalse()
        assertThat(store.load(dir)).isNull()
    }

    @Test fun `oversized data is refused`() {
        val dir = temp.newFolder("torrent-4")
        assertThat(store.save(dir, ByteArray(TorrentResumeStore.MAX_RESUME_BYTES + 1))).isFalse()
    }

    @Test fun `delete removes the file`() {
        val dir = temp.newFolder("torrent-5")
        store.save(dir, byteArrayOf(9, 9, 9))
        assertThat(store.delete(dir)).isTrue()
        assertThat(store.load(dir)).isNull()
    }

    @Test fun `overwriting keeps the newest bytes`() {
        val dir = temp.newFolder("torrent-6")
        store.save(dir, byteArrayOf(1))
        store.save(dir, byteArrayOf(2, 3))
        assertThat(store.load(dir)).isEqualTo(byteArrayOf(2, 3))
    }
}
