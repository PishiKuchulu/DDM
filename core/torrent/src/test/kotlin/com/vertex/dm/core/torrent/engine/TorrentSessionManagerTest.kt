package com.vertex.dm.core.torrent.engine

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * AUD-520: TorrentSessionManager applies proxy/DHT/upload settings.
 *
 * Scope note: with no live native session the settings are remembered as
 * pendingSettings and re-applied when a session starts. The observable
 * surface on the JVM is therefore the pending record (read here via
 * reflection, since it is intentionally private) plus the no-throw
 * guarantee for an overflowing upload limit. Verifying that
 * stopDht/startDht is actually invoked on the native session needs a
 * device/emulator with libtorrent loaded, so that half is recorded as
 * unverified rather than faked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TorrentSessionManagerTest {

    private fun pending(manager: TorrentSessionManager): TorrentSessionManager.TorrentSettings {
        val field = TorrentSessionManager::class.java.getDeclaredField("pendingSettings")
        field.isAccessible = true
        return field.get(manager) as TorrentSessionManager.TorrentSettings
    }

    @Test fun `applyTorrentSettings remembers manual socks5 proxy`() {
        val manager = TorrentSessionManager()
        manager.applyTorrentSettings(
            proxy = ProxySettings(
                mode = ProxyMode.MANUAL,
                type = ProxyType.SOCKS5,
                host = "proxy.example.com",
                port = 1080,
            ),
            dhtEnabled = true,
            uploadLimitBps = 0L,
        )
        val pending = pending(manager)
        assertThat(pending.proxy.host).isEqualTo("proxy.example.com")
        assertThat(pending.proxy.port).isEqualTo(1080)
        assertThat(pending.proxy.type).isEqualTo(ProxyType.SOCKS5)
        assertThat(pending.proxy.mode).isEqualTo(ProxyMode.MANUAL)
        assertThat(pending.dhtEnabled).isTrue()
        assertThat(manager.isRunning()).isFalse()
    }

    @Test fun `dht disabled is remembered and no session is started`() {
        val manager = TorrentSessionManager()
        manager.applyTorrentSettings(
            proxy = ProxySettings(mode = ProxyMode.NONE),
            dhtEnabled = false,
            uploadLimitBps = 0L,
        )
        assertThat(pending(manager).dhtEnabled).isFalse()
        assertThat(manager.isRunning()).isFalse()
    }

    @Test fun `upload limit Long MAX_VALUE does not throw`() {
        val manager = TorrentSessionManager()
        manager.applyTorrentSettings(
            proxy = ProxySettings(mode = ProxyMode.NONE),
            dhtEnabled = true,
            uploadLimitBps = Long.MAX_VALUE,
        )
        // Stored raw; the Int clamp happens in applyPack when a live session
        // exists, so the only JVM-level guarantee is no-throw + retention.
        assertThat(pending(manager).uploadLimitBps).isEqualTo(Long.MAX_VALUE)
    }
}
