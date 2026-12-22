package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI

/**
 * Verifies the routing rules of the settings-backed proxy selector:
 * SYSTEM defers to the default selector, NONE forces a direct connection and
 * MANUAL maps HTTP/HTTPS to java.net.Proxy.Type.HTTP and SOCKS5 to SOCKS.
 */
class DynamicProxySelectorTest {

    private class FakeProvider(
        settings: ProxySettings,
    ) : ProxySettingsProvider {
        override val settings = MutableStateFlow(settings)
    }

    private val httpsUri = URI("https://example.com/file.bin")

    @Test
    fun `none mode never proxies`() {
        val selector = DynamicProxySelector(
            FakeProvider(ProxySettings(mode = ProxyMode.NONE)),
            defaultSelector = null,
        )
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(httpsUri))
    }

    @Test
    fun `system mode defers to the default selector`() {
        val fallback = listOf(Proxy.NO_PROXY)
        val selector = DynamicProxySelector(
            FakeProvider(ProxySettings(mode = ProxyMode.SYSTEM)),
            defaultSelector = object : java.net.ProxySelector() {
                override fun select(uri: URI?) = fallback
                override fun connectFailed(
                    uri: URI?,
                    sa: java.net.SocketAddress?,
                    ioe: java.io.IOException?,
                ) = Unit
            },
        )
        assertEquals(fallback, selector.select(httpsUri))
    }

    @Test
    fun `manual http proxy maps to ProxyType HTTP`() {
        val selector = DynamicProxySelector(
            FakeProvider(
                ProxySettings(
                    mode = ProxyMode.MANUAL,
                    type = ProxyType.HTTP,
                    host = "proxy.vertex.test",
                    port = 3128,
                ),
            ),
            defaultSelector = null,
        )
        val proxies = selector.select(httpsUri)
        assertEquals(1, proxies.size)
        assertEquals(Proxy.Type.HTTP, proxies[0].type())
        val address = proxies[0].address() as InetSocketAddress
        assertEquals("proxy.vertex.test", address.hostName)
        assertEquals(3128, address.port)
    }

    @Test
    fun `manual https proxy tunnels via HTTP CONNECT`() {
        val selector = DynamicProxySelector(
            FakeProvider(
                ProxySettings(
                    mode = ProxyMode.MANUAL,
                    type = ProxyType.HTTPS,
                    host = "secure-proxy.vertex.test",
                    port = 8443,
                ),
            ),
            defaultSelector = null,
        )
        val proxies = selector.select(httpsUri)
        assertEquals(Proxy.Type.HTTP, proxies.single().type())
    }

    @Test
    fun `manual socks5 proxy maps to ProxyType SOCKS`() {
        val selector = DynamicProxySelector(
            FakeProvider(
                ProxySettings(
                    mode = ProxyMode.MANUAL,
                    type = ProxyType.SOCKS5,
                    host = "socks.vertex.test",
                    port = 1080,
                ),
            ),
            defaultSelector = null,
        )
        val proxies = selector.select(httpsUri)
        assertEquals(1, proxies.size)
        assertEquals(Proxy.Type.SOCKS, proxies[0].type())
    }

    @Test
    fun `invalid manual config degrades to system instead of breaking`() {
        val selector = DynamicProxySelector(
            FakeProvider(
                ProxySettings(mode = ProxyMode.MANUAL, host = "", port = 8080),
            ),
            defaultSelector = null,
        )
        // No default selector on this JVM stub -> falls back to direct.
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(httpsUri))
    }

    @Test
    fun `null uri never proxies`() {
        val selector = DynamicProxySelector(
            FakeProvider(
                ProxySettings(mode = ProxyMode.MANUAL, host = "p", port = 1),
            ),
            defaultSelector = null,
        )
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(null))
    }

    @Test
    fun `changing settings affects the next select immediately`() {
        val provider = FakeProvider(ProxySettings(mode = ProxyMode.NONE))
        val selector = DynamicProxySelector(provider, defaultSelector = null)
        assertEquals(listOf(Proxy.NO_PROXY), selector.select(httpsUri))

        provider.settings.value = ProxySettings(
            mode = ProxyMode.MANUAL,
            type = ProxyType.HTTP,
            host = "live.vertex.test",
            port = 8080,
        )
        val proxy = selector.select(httpsUri).single()
        assertEquals(Proxy.Type.HTTP, proxy.type())
        assertTrue(proxy.address() is InetSocketAddress)
    }
}
