package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * [ProxySelector] backed by the persisted [com.vertex.dm.core.common.ProxySettings],
 * so changing the proxy in Settings takes effect on the very next connection —
 * no client rebuild, no app restart.
 *
 * - SYSTEM → defers to the JVM default selector (Android system proxy).
 * - NONE   → [Proxy.NO_PROXY] even when the system advertises a proxy.
 * - MANUAL → HTTP/HTTPS map to [Proxy.Type.HTTP] (CONNECT tunneling for
 *   https:// URLs); SOCKS5 maps to [Proxy.Type.SOCKS].
 *
 * An invalid MANUAL config (blank host / bad port) degrades to SYSTEM rather
 * than breaking every connection.
 */
class DynamicProxySelector(
    private val provider: ProxySettingsProvider,
    private val defaultSelector: ProxySelector? = ProxySelector.getDefault(),
) : ProxySelector() {

    override fun select(uri: URI?): List<Proxy> {
        val uri = uri ?: return listOf(Proxy.NO_PROXY)
        val settings = provider.settings.value
        return when (settings.mode) {
            ProxyMode.NONE -> listOf(Proxy.NO_PROXY)

            ProxyMode.SYSTEM -> systemProxies(uri)

            ProxyMode.MANUAL -> {
                if (!settings.isUsable) systemProxies(uri) else listOf(settings.toJavaProxy())
            }
        }
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        // Deliberately silent: failures surface through OkHttp's own error
        // mapping. Never log credentials or full URIs here.
    }

    private fun systemProxies(uri: URI): List<Proxy> =
        runCatching { defaultSelector?.select(uri) }.getOrNull()
            ?: listOf(Proxy.NO_PROXY)

    private fun ProxySettings.toJavaProxy(): Proxy = Proxy(
        when (type) {
            ProxyType.SOCKS5 -> Proxy.Type.SOCKS
            // java.net.Proxy.Type has no distinct HTTPS proxy transport; HTTP CONNECT
            // tunneling over Proxy.Type.HTTP is used for both HTTP and HTTPS targets.
            ProxyType.HTTP, ProxyType.HTTPS -> Proxy.Type.HTTP
        },
        InetSocketAddress.createUnresolved(host.trim(), port),
    )
}
