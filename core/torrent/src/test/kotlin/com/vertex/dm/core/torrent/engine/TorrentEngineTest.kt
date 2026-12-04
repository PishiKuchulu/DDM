package com.vertex.dm.core.torrent.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * AUD-521/564/584 (closest achievable on the JVM): TorrentEngine's
 * source-size guard and tracker bookkeeping that do not need a live
 * libtorrent session.
 *
 * NOT covered here, with reasons: removeTracker removing only one URL and
 * metadataOf rejecting "../" paths both need a live TorrentHandle /
 * TorrentInfo, which only exist after the native session starts — the
 * Android .so cannot load on the JVM, so those paths need a device or
 * emulator run. The two-peer test (RT-09) is in the same boat.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorrentEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun engine() = TorrentEngine(context, TorrentSessionManager())

    private fun readSource(engine: TorrentEngine, uri: String): ByteArray {
        val method = TorrentEngine::class.java.getDeclaredMethod(
            "readSource", String::class.java,
        )
        method.isAccessible = true
        return method.invoke(engine, uri) as ByteArray
    }

    @Test fun `readSource rejects oversized file uri before full read`() {
        val big = File(tmp.root, "big.torrent")
        // 17 MiB of zeros, written sparsely so the test stays cheap.
        java.io.RandomAccessFile(big, "rw").use { it.setLength(17L * 1024 * 1024) }
        val thrown = runCatching { readSource(engine(), "file://${big.absolutePath}") }
            .exceptionOrNull()
        // Reflection wraps the guard's exception; assert on the cause.
        val root = (thrown as? java.lang.reflect.InvocationTargetException)?.cause ?: thrown
        assertThat(root).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(root!!.message).contains("16 MiB")
    }

    @Test fun `readSource reads a small file uri`() {
        val small = tmp.newFile("small.torrent")
        small.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertThat(readSource(engine(), "file://${small.absolutePath}"))
            .isEqualTo(byteArrayOf(1, 2, 3, 4))
    }

    @Test fun `removeTracker absent returns false without a handle`() {
        assertThat(engine().removeTracker(123L, "udp://tracker.example.com:1337/announce")).isFalse()
        assertThat(engine().trackers(123L)).isEmpty()
    }
}
