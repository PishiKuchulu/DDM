package com.vertex.dm.core.network.proxy

import com.vertex.dm.core.common.ProxyMode
import com.vertex.dm.core.common.ProxySettings
import com.vertex.dm.core.common.ProxyType
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The SOCKS5 credentials collected in Settings must actually reach the
 * proxy handshake; OkHttp's proxy authenticator never sees SOCKS traffic,
 * so the JVM socket authenticator is the only route.
 */
class SocksProxyAuthenticatorTest {

    private class FakeProvider(
        settings: ProxySettings,
    ) : ProxySettingsProvider {
        override val settings = MutableStateFlow(settings)
    }

    private fun authenticator(settings: ProxySettings) =
        SocksProxyAuthenticator(FakeProvider(settings))

    private val socks = ProxySettings(
        mode = ProxyMode.MANUAL,
        type = ProxyType.SOCKS5,
        host = "proxy.example.com",
        port = 1080,
        username = "user",
        password = "secret",
    )

    @Test
    fun `answers matching socks5 proxy`() {
        val auth = authenticator(socks).credentialsFor("proxy.example.com", 1080, "SOCKS5")
        assertEquals("user", auth?.userName)
        assertEquals("secret", auth?.password?.concatToString())
    }

    @Test
    fun `ignores other hosts and ports`() {
        val auth = authenticator(socks)
        assertNull(auth.credentialsFor("other.example.com", 1080, "SOCKS5"))
        assertNull(auth.credentialsFor("proxy.example.com", 1081, "SOCKS5"))
    }

    @Test
    fun `ignores http proxy settings and non-manual modes`() {
        val http = authenticator(socks.copy(type = ProxyType.HTTP))
        assertNull(http.credentialsFor("proxy.example.com", 1080, "SOCKS5"))
        val system = authenticator(socks.copy(mode = ProxyMode.SYSTEM))
        assertNull(system.credentialsFor("proxy.example.com", 1080, "SOCKS5"))
    }

    @Test
    fun `ignores missing username`() {
        val noUser = authenticator(socks.copy(username = null))
        assertNull(noUser.credentialsFor("proxy.example.com", 1080, "SOCKS5"))
    }

    @Test
    fun `ignores non-socks protocols`() {
        val auth = authenticator(socks)
        assertNull(auth.credentialsFor("proxy.example.com", 1080, "HTTP"))
    }
}
